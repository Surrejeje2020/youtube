package io.github.surrejeje2020.iscrizioni.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Errore della YouTube Data API con un messaggio leggibile. */
class YouTubeException(message: String) : Exception(message)

/**
 * YouTube Data API v3 con la sola chiave API: legge solo dati pubblici.
 * Le iscrizioni si leggono se il canale le rende pubbliche.
 */
object YouTubeApi {
    private const val BASE = "https://www.googleapis.com/youtube/v3"

    data class Channel(val id: String, val title: String)
    data class Subscription(val channelId: String, val title: String, val avatarUrl: String?)

    /**
     * Trova un canale da quello che scrive l'utente: @handle, handle, link del canale o ID "UC…".
     * channels.list costa 1 unità.
     */
    suspend fun findChannel(apiKey: String, input: String): Channel {
        val text = input.trim()
        val id = Regex("""(UC[A-Za-z0-9_-]{22})""").find(text)?.value
        val query = if (id != null) {
            "id=$id"
        } else {
            val handle = Regex("""@([A-Za-z0-9._-]+)""").find(text)?.groupValues?.get(1)
                ?: text.substringAfterLast('/').removePrefix("@")
            if (handle.isEmpty()) throw YouTubeException("Scrivi l'@handle del canale o il suo link.")
            "forHandle=" + URLEncoder.encode("@$handle", "UTF-8")
        }
        val json = get("$BASE/channels?part=snippet&$query", apiKey)
        val item = json.optJSONArray("items")?.optJSONObject(0)
            ?: throw YouTubeException("Nessun canale trovato con \"$text\".")
        return Channel(item.getString("id"), item.optJSONObject("snippet")?.optString("title").orEmpty())
    }

    /** Tutte le iscrizioni di un canale, in ordine alfabetico (1 unità per pagina da 50). */
    suspend fun subscriptions(apiKey: String, channelId: String): List<Subscription> {
        val out = mutableListOf<Subscription>()
        var pageToken: String? = null
        do {
            val url = "$BASE/subscriptions?part=snippet&channelId=$channelId&maxResults=50&order=alphabetical" +
                (pageToken?.let { "&pageToken=$it" } ?: "")
            val json = get(url, apiKey)
            val items = json.optJSONArray("items")
            if (items != null) for (i in 0 until items.length()) {
                val sn = items.optJSONObject(i)?.optJSONObject("snippet") ?: continue
                val id = sn.optJSONObject("resourceId")?.optString("channelId").orEmpty()
                if (id.isEmpty()) continue
                val thumbs = sn.optJSONObject("thumbnails")
                val avatar = (thumbs?.optJSONObject("medium") ?: thumbs?.optJSONObject("default"))?.optString("url")
                out += Subscription(id, sn.optString("title"), avatar?.takeIf { it.isNotEmpty() })
            }
            pageToken = json.optString("nextPageToken").takeIf { it.isNotEmpty() }
        } while (pageToken != null)
        return out.sortedBy { it.title.lowercase() }
    }

    suspend fun get(url: String, apiKey: String): JSONObject = withContext(Dispatchers.IO) {
        val conn = URL("$url&key=" + URLEncoder.encode(apiKey, "UTF-8")).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw YouTubeException(describeError(code, body))
            JSONObject(body)
        } finally {
            conn.disconnect()
        }
    }

    private fun describeError(code: Int, body: String): String {
        val error = runCatching { JSONObject(body).getJSONObject("error") }.getOrNull()
        val reasons = buildSet {
            error?.optJSONArray("errors")?.let { a -> for (i in 0 until a.length()) add(a.optJSONObject(i)?.optString("reason")) }
            error?.optJSONArray("details")?.let { a -> for (i in 0 until a.length()) add(a.optJSONObject(i)?.optString("reason")) }
        }
        return when {
            "subscriptionForbidden" in reasons ->
                "Le iscrizioni di questo canale sono private. Rendile pubbliche da youtube.com/account_privacy " +
                    "(disattiva \"Mantieni private tutte le mie iscrizioni\"), poi riprova."
            "API_KEY_INVALID" in reasons -> "Chiave YouTube non valida: controllala nelle Impostazioni."
            "quotaExceeded" in reasons -> "Quota giornaliera della YouTube Data API esaurita: riprova domani."
            "SERVICE_DISABLED" in reasons || "accessNotConfigured" in reasons ->
                "La YouTube Data API non è abilitata nel progetto Google Cloud."
            "subscriberNotFound" in reasons || "channelNotFound" in reasons -> "YouTube non trova questo canale."
            else -> "Errore YouTube $code (${reasons.filterNotNull().filter { it.isNotEmpty() }.joinToString()}): " +
                error?.optString("message").orEmpty()
        }
    }
}
