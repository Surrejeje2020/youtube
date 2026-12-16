package io.github.surrejeje2020.iscrizioni.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Errore della YouTube Data API con un messaggio leggibile. */
class YouTubeException(message: String, val httpCode: Int) : Exception(message)

/** Chiamate alla YouTube Data API v3 fatte con il token OAuth dell'utente. */
object YouTubeApi {
    private const val BASE = "https://www.googleapis.com/youtube/v3"

    /** Nome del canale YouTube dell'utente collegato, o null se l'account non ne ha uno. */
    suspend fun myChannelTitle(token: String): String? {
        val json = get("$BASE/channels?part=snippet&mine=true", token)
        return json.optJSONArray("items")?.optJSONObject(0)?.optJSONObject("snippet")?.optString("title")
            ?.takeIf { it.isNotEmpty() }
    }

    suspend fun get(url: String, token: String): JSONObject = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw YouTubeException(describeError(code, body), code)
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
            code == 401 -> "Accesso a Google scaduto: accedi di nuovo dalle Impostazioni."
            "quotaExceeded" in reasons -> "Quota giornaliera della YouTube Data API esaurita: riprova domani."
            "SERVICE_DISABLED" in reasons || "accessNotConfigured" in reasons ->
                "La YouTube Data API non è abilitata nel progetto Google Cloud."
            code == 403 -> "YouTube ha rifiutato la richiesta (errore 403)."
            else -> "Errore YouTube $code: ${error?.optString("message").orEmpty()}"
        }
    }
}
