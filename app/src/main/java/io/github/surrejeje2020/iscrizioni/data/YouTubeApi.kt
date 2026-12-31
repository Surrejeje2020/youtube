package io.github.surrejeje2020.iscrizioni.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant

/** Errore della YouTube Data API con un messaggio leggibile. */
class YouTubeException(message: String, val notFound: Boolean = false) : Exception(message)

/**
 * YouTube Data API v3 con la sola chiave API: legge solo dati pubblici.
 * Le iscrizioni si leggono se il canale le rende pubbliche.
 */
object YouTubeApi {
    private const val BASE = "https://www.googleapis.com/youtube/v3"

    data class Channel(val id: String, val title: String)
    data class Subscription(val channelId: String, val title: String, val avatarUrl: String?, val description: String = "")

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
            if (handle.isEmpty()) throw YouTubeException("Type the channel's @handle or its link.")
            "forHandle=" + URLEncoder.encode("@$handle", "UTF-8")
        }
        val json = get("$BASE/channels?part=snippet&$query", apiKey)
        val item = json.optJSONArray("items")?.optJSONObject(0)
            ?: throw YouTubeException("No channel found for \"$text\".")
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
                out += Subscription(id, sn.optString("title"), avatar?.takeIf { it.isNotEmpty() }, sn.optString("description"))
            }
            pageToken = json.optString("nextPageToken").takeIf { it.isNotEmpty() }
        } while (pageToken != null)
        return out.sortedBy { it.title.lowercase() }
    }

    /** Un video con i dettagli che servono alla Home. */
    data class Video(
        val id: String,
        val title: String,
        val channelId: String,
        val channelTitle: String,
        val publishedAt: Instant,
        val durationSeconds: Long,
        val thumbnailUrl: String?,
    )

    /** Riferimento a un video in una playlist, con la data di pubblicazione. */
    data class VideoRef(val id: String, val publishedAt: Instant, val membersOnly: Boolean = false)

    /**
     * Ultimi video lunghi di un canale dalla playlist "UULF" (stesso suffisso dell'ID canale):
     * dovrebbe escludere gli Shorts. playlistItems.list costa 1 unità.
     * Se il canale non ha video lunghi la playlist non esiste: lista vuota.
     */
    suspend fun latestLongUploads(apiKey: String, channelId: String, max: Int = 5): List<VideoRef> =
        playlistVideos(apiKey, "UULF" + channelId.removePrefix("UC"), max)

    /**
     * Video lunghi più dirette concluse: unisce la playlist "UULF" con "UULV" (le live, che YouTube tiene a parte)
     * e tiene i più recenti. Costa 2 unità. Un canale senza live non ha la playlist UULV: conta come vuota.
     */
    suspend fun latestLongUploadsAndLives(apiKey: String, channelId: String, max: Int = 5, member: Boolean = false): List<VideoRef> {
        val suffix = channelId.removePrefix("UC")
        val long = playlistVideos(apiKey, "UULF$suffix", max)
        val lives = playlistVideos(apiKey, "UULV$suffix", max)
        // Build 44: i video solo per membri stanno nella playlist "UUMO" (non documentata, 1 unità in più).
        // Se YouTube la rifiuta non si blocca l'aggiornamento: l'errore finisce nel registro di Diagnostics.
        val members = if (!member) emptyList() else try {
            playlistVideos(apiKey, "UUMO$suffix", max).map { it.copy(membersOnly = true) }
        } catch (e: YouTubeException) {
            ErrorLog.add("Members videos", "$channelId: ${e.message.orEmpty()}")
            emptyList()
        }
        return (long + lives + members).distinctBy { it.id }.sortedByDescending { it.publishedAt }.take(max)
    }

    /** Ultimi Shorts di un canale dalla playlist "UUSH": serve solo alla verifica. */
    suspend fun latestShorts(apiKey: String, channelId: String, max: Int = 5): List<VideoRef> =
        playlistVideos(apiKey, "UUSH" + channelId.removePrefix("UC"), max)

    private suspend fun playlistVideos(apiKey: String, playlist: String, max: Int): List<VideoRef> {
        val json = try {
            get("$BASE/playlistItems?part=contentDetails&playlistId=$playlist&maxResults=$max", apiKey)
        } catch (e: YouTubeException) {
            if (e.notFound) return emptyList() else throw e
        }
        val items = json.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val cd = items.optJSONObject(i)?.optJSONObject("contentDetails") ?: return@mapNotNull null
            val id = cd.optString("videoId").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val at = runCatching { Instant.parse(cd.optString("videoPublishedAt")) }.getOrNull() ?: return@mapNotNull null
            VideoRef(id, at)
        }
    }

    /** Dettagli di fino a 50 video in una chiamata (videos.list, 1 unità). */
    suspend fun videos(apiKey: String, ids: List<String>): List<Video> {
        if (ids.isEmpty()) return emptyList()
        require(ids.size <= 50)
        val json = get("$BASE/videos?part=snippet,contentDetails&id=${ids.joinToString(",")}", apiKey)
        val items = json.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val item = items.optJSONObject(i) ?: return@mapNotNull null
            val sn = item.optJSONObject("snippet") ?: return@mapNotNull null
            if (sn.optString("liveBroadcastContent") == "upcoming") return@mapNotNull null // prime e live future
            val thumbs = sn.optJSONObject("thumbnails")
            val thumb = (thumbs?.optJSONObject("high") ?: thumbs?.optJSONObject("medium"))?.optString("url")
            Video(
                id = item.getString("id"),
                title = sn.optString("title"),
                channelId = sn.optString("channelId"),
                channelTitle = sn.optString("channelTitle"),
                publishedAt = runCatching { Instant.parse(sn.optString("publishedAt")) }.getOrDefault(Instant.EPOCH),
                durationSeconds = runCatching {
                    Duration.parse(item.optJSONObject("contentDetails")?.optString("duration")).seconds
                }.getOrDefault(0),
                thumbnailUrl = thumb?.takeIf { it.isNotEmpty() },
            )
        }
    }

    /** La descrizione di un video, per i capitoli e il player (videos.list, 1 unità). */
    suspend fun description(apiKey: String, videoId: String): String? {
        val json = get("$BASE/videos?part=snippet&id=$videoId", apiKey)
        return json.optJSONArray("items")?.optJSONObject(0)?.optJSONObject("snippet")?.optString("description")
    }

    /** Un canale trovato, con i dati per la scheda di un suggerimento. */
    data class ChannelInfo(val id: String, val title: String, val avatarUrl: String?, val subscribers: Long?)

    /** Dettagli di fino a 50 canali (channels.list, 1 unità). */
    suspend fun channelsByIds(apiKey: String, ids: List<String>): List<ChannelInfo> {
        if (ids.isEmpty()) return emptyList()
        require(ids.size <= 50)
        val json = get("$BASE/channels?part=snippet,statistics&id=${ids.joinToString(",")}", apiKey)
        val items = json.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val item = items.optJSONObject(i) ?: return@mapNotNull null
            val sn = item.optJSONObject("snippet") ?: return@mapNotNull null
            val st = item.optJSONObject("statistics")
            val thumbs = sn.optJSONObject("thumbnails")
            val avatar = (thumbs?.optJSONObject("medium") ?: thumbs?.optJSONObject("default"))?.optString("url")
            ChannelInfo(
                id = item.getString("id"),
                title = sn.optString("title"),
                avatarUrl = avatar?.takeIf { it.isNotEmpty() },
                subscribers = st?.takeIf { !it.optBoolean("hiddenSubscriberCount") }?.optString("subscriberCount")?.toLongOrNull(),
            )
        }
    }

    /** L'ID del canale con questo @handle, se esiste (channels.list, 1 unità). */
    suspend fun channelIdForHandle(apiKey: String, handle: String): String? {
        val h = handle.trim().removePrefix("@").takeIf { it.isNotEmpty() } ?: return null
        val json = get("$BASE/channels?part=id&forHandle=" + URLEncoder.encode("@$h", "UTF-8"), apiKey)
        return json.optJSONArray("items")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotEmpty() }
    }

    /** Primo canale che risponde a una ricerca (search.list: costa 100 unità, va usata con parsimonia). */
    suspend fun searchChannel(apiKey: String, query: String): String? {
        val json = get(
            "$BASE/search?part=snippet&type=channel&maxResults=1&q=" + URLEncoder.encode(query, "UTF-8"),
            apiKey, cost = 100,
        )
        return json.optJSONArray("items")?.optJSONObject(0)?.optJSONObject("id")?.optString("channelId")
            ?.takeIf { it.isNotEmpty() }
    }

    suspend fun get(url: String, apiKey: String, cost: Int = 1): JSONObject = withContext(Dispatchers.IO) {
        QuotaTracker.add(cost) // anche le richieste fallite consumano quota
        val conn = URL("$url&key=" + URLEncoder.encode(apiKey, "UTF-8")).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw YouTubeException(describeError(code, body), notFound = code == 404)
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
                "This channel's subscriptions are private. Make them public at youtube.com/account_privacy " +
                    "(turn off \"Keep all my subscriptions private\"), then try again."
            "API_KEY_INVALID" in reasons -> "Invalid YouTube key: check it in Settings."
            "quotaExceeded" in reasons -> "YouTube Data API daily quota used up: try again tomorrow."
            "SERVICE_DISABLED" in reasons || "accessNotConfigured" in reasons ->
                "The YouTube Data API is not enabled in the Google Cloud project."
            "subscriberNotFound" in reasons || "channelNotFound" in reasons -> "YouTube cannot find this channel."
            else -> "YouTube error $code (${reasons.filterNotNull().filter { it.isNotEmpty() }.joinToString()}): " +
                error?.optString("message").orEmpty()
        }
    }
}
