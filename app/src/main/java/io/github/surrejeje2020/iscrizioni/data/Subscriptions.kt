package io.github.surrejeje2020.iscrizioni.data

import android.content.Context
import io.github.surrejeje2020.iscrizioni.db.AppDatabase
import io.github.surrejeje2020.iscrizioni.db.ChannelEntity
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Iscriversi e disiscriversi dall'app, con l'accesso Google.
 * Dopo ogni modifica il database sul telefono si aggiorna subito, senza rileggere tutte le iscrizioni.
 */
object Subscriptions {
    private const val API = "https://www.googleapis.com/youtube/v3/subscriptions"
    private const val NEW_CHANNEL_SEEN_MS = 14L * 24 * 60 * 60 * 1000

    /** subscriptions.insert (50 unità). Restituisce null se va bene, altrimenti il messaggio d'errore. */
    suspend fun subscribe(context: Context, channelId: String, title: String, avatarUrl: String?): String? = attempt(context, "Subscribe") {
        val body = JSONObject().put(
            "snippet",
            JSONObject().put("resourceId", JSONObject().put("kind", "youtube#channel").put("channelId", channelId)),
        ).toString()
        try {
            GoogleAuth.authRequest(context, "POST", "$API?part=snippet", body, cost = 50)
        } catch (e: GoogleAuthException) {
            // Già iscritto (per esempio da un altro dispositivo): va bene lo stesso.
            if (e.message?.contains("already exists", ignoreCase = true) != true) throw e
        }
        AppDatabase.get(context).channels().upsert(listOf(ChannelEntity(channelId, title, avatarUrl)))
        FeedRepository.get(context).syncChannel(channelId, seenBefore = System.currentTimeMillis() - NEW_CHANNEL_SEEN_MS)
    }

    /** Trova l'iscrizione (1 unità) e la cancella (50 unità). */
    suspend fun unsubscribe(context: Context, channelId: String): String? = attempt(context, "Unsubscribe") {
        val found = GoogleAuth.authGet(
            context,
            "$API?part=id&mine=true&forChannelId=" + URLEncoder.encode(channelId, "UTF-8"),
        )
        val subscriptionId = found.optJSONArray("items")?.optJSONObject(0)?.optString("id")
        if (!subscriptionId.isNullOrEmpty()) {
            GoogleAuth.authRequest(context, "DELETE", "$API?id=" + URLEncoder.encode(subscriptionId, "UTF-8"), null, cost = 50)
        }
        AppDatabase.get(context).removeChannel(channelId)
    }

    private suspend fun attempt(context: Context, where: String, block: suspend () -> Unit): String? {
        val google = SettingsStore(context).googleChannel.first()
            ?: return "First sign in with Google in Settings."
        val mine = SettingsStore(context).myChannel.first()
        if (mine != null && mine.id != google.id) {
            return "Google sign-in is on channel ${google.title}, not ${mine.title}: sign in again in Settings."
        }
        return try {
            block()
            null
        } catch (e: GoogleAuthException) {
            (e.message ?: "Google error.").also { ErrorLog.add(where, it) }
        } catch (e: java.io.IOException) {
            ErrorLog.add(where, "Network: ${e.javaClass.simpleName} ${e.message.orEmpty()}")
            "No connection: try again."
        }
    }
}
