package io.github.surrejeje2020.iscrizioni.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.browser.customtabs.CustomTabsIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Accesso Google per iscriversi e disiscriversi dall'app (scope youtube).
 * Si fa nella pagina di Google aperta in una scheda di Chrome, che per YouTube fa scegliere anche il canale
 * (account brand compresi). OAuth per app installate con PKCE: niente client secret, il ritorno all'app
 * passa dallo schema URI personalizzato del pacchetto.
 */
object GoogleAuth {
    const val REDIRECT_SCHEME = "io.github.surrejeje2020.iscrizioni"
    const val REDIRECT_URI = "$REDIRECT_SCHEME:/oauth2redirect"
    private const val SCOPE = "https://www.googleapis.com/auth/youtube"
    private const val REFRESH_TOKEN = "google_refresh_token"
    private const val PENDING = "oauth_pending"

    /** Il token di accesso dura un'ora: lo teniamo in memoria. */
    @Volatile private var accessToken: Pair<String, Long>? = null

    /** Apre la pagina di accesso di Google. */
    suspend fun start(context: Context) {
        val clientId = SettingsStore(context).oauthClientId.first()
            ?: throw GoogleAuthException("First paste the OAuth client ID above and save it.")
        val verifier = randomString(64)
        val state = randomString(24)
        // Verifier e state servono al ritorno, anche se nel frattempo Android ha chiuso l'app.
        context.getSharedPreferences(PENDING, Context.MODE_PRIVATE).edit()
            .putString("verifier", verifier).putString("state", state).apply()
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
        val url = Uri.parse("https://accounts.google.com/o/oauth2/v2/auth").buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", SCOPE)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .appendQueryParameter("prompt", "select_account consent")
            .build()
        CustomTabsIntent.Builder().build().launchUrl(context, url)
    }

    /** Ritorno dalla pagina di Google: scambia il codice con i token e legge il canale collegato. */
    suspend fun finish(context: Context, redirect: Uri): YouTubeApi.Channel {
        val prefs = context.getSharedPreferences(PENDING, Context.MODE_PRIVATE)
        val verifier = prefs.getString("verifier", null)
        val state = prefs.getString("state", null)
        prefs.edit().clear().apply()
        redirect.getQueryParameter("error")?.let {
            throw GoogleAuthException(if (it == "access_denied") "Sign-in cancelled." else "Google replied: $it")
        }
        val code = redirect.getQueryParameter("code") ?: throw GoogleAuthException("Google did not return a code.")
        if (verifier == null || state == null || redirect.getQueryParameter("state") != state) {
            throw GoogleAuthException("Unrecognised reply from Google: sign in again.")
        }
        val clientId = SettingsStore(context).oauthClientId.first() ?: throw GoogleAuthException("Client ID missing.")
        val json = postForm(
            "https://oauth2.googleapis.com/token",
            mapOf(
                "code" to code, "client_id" to clientId, "redirect_uri" to REDIRECT_URI,
                "grant_type" to "authorization_code", "code_verifier" to verifier,
            ),
        )
        val refresh = json.optString("refresh_token").takeIf { it.isNotEmpty() }
            ?: throw GoogleAuthException("Google gave no long-lived token: disconnect and try again.")
        SecretStore(context).save(REFRESH_TOKEN, refresh)
        remember(json)
        val channel = myChannel(context)
        SettingsStore(context).setGoogleChannel(channel)
        return channel
    }

    /** Un token di accesso valido, rinnovato se serve. */
    suspend fun token(context: Context): String {
        accessToken?.let { (t, exp) -> if (System.currentTimeMillis() < exp) return t }
        val refresh = SecretStore(context).flow(REFRESH_TOKEN).first()
            ?: throw GoogleAuthException("Sign in with Google in Settings.")
        val clientId = SettingsStore(context).oauthClientId.first() ?: throw GoogleAuthException("Client ID missing.")
        val json = postForm(
            "https://oauth2.googleapis.com/token",
            mapOf("client_id" to clientId, "refresh_token" to refresh, "grant_type" to "refresh_token"),
        )
        return remember(json)
    }

    /** Il canale YouTube dell'account con cui si è fatto l'accesso (channels.list mine=true, 1 unità). */
    suspend fun myChannel(context: Context): YouTubeApi.Channel {
        val json = authGet(context, "https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true")
        val item = json.optJSONArray("items")?.optJSONObject(0)
            ?: throw GoogleAuthException("This account has no YouTube channel: sign in again and pick the right channel.")
        return YouTubeApi.Channel(item.getString("id"), item.optJSONObject("snippet")?.optString("title").orEmpty())
    }

    /** Scollega: revoca il token presso Google e lo cancella dal telefono. */
    suspend fun disconnect(context: Context) {
        val refresh = SecretStore(context).flow(REFRESH_TOKEN).first()
        if (refresh != null) runCatching { postForm("https://oauth2.googleapis.com/revoke", mapOf("token" to refresh)) }
        SecretStore(context).save(REFRESH_TOKEN, "")
        accessToken = null
        SettingsStore(context).setGoogleChannel(null)
    }

    private fun remember(json: JSONObject): String {
        val token = json.optString("access_token").takeIf { it.isNotEmpty() }
            ?: throw GoogleAuthException("Google gave no access token.")
        val seconds = json.optLong("expires_in", 3600)
        accessToken = token to (System.currentTimeMillis() + (seconds - 60) * 1000)
        return token
    }

    /** GET autenticato verso la YouTube Data API. */
    suspend fun authGet(context: Context, url: String, cost: Int = 1): JSONObject =
        authRequest(context, "GET", url, null, cost)

    /** Richiesta autenticata verso la YouTube Data API (per iscriversi e disiscriversi). */
    suspend fun authRequest(context: Context, method: String, url: String, body: String?, cost: Int): JSONObject {
        val token = token(context)
        return withContext(Dispatchers.IO) {
            QuotaTracker.add(cost)
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val msg = runCatching { JSONObject(text).getJSONObject("error").optString("message") }.getOrNull()
                    throw GoogleAuthException("YouTube error $code${msg?.let { ": $it" } ?: ""}")
                }
                if (text.isBlank()) JSONObject() else JSONObject(text)
            } finally {
                conn.disconnect()
            }
        }
    }

    private suspend fun postForm(url: String, params: Map<String, String>): JSONObject = withContext(Dispatchers.IO) {
        val body = params.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val err = runCatching { JSONObject(text) }.getOrNull()
                val kind = err?.optString("error").orEmpty()
                val desc = err?.optString("error_description").orEmpty()
                throw GoogleAuthException(
                    when (kind) {
                        "invalid_grant" -> "Google access expired or was revoked: sign in again in Settings."
                        "invalid_client", "unauthorized_client" -> "Invalid client ID: check you copied all of it."
                        else -> "Google error $code: ${listOf(kind, desc).filter { it.isNotEmpty() }.joinToString(" – ")}"
                    }
                )
            }
            JSONObject(text)
        } catch (e: IOException) {
            throw GoogleAuthException("No connection: try again.")
        } finally {
            conn.disconnect()
        }
    }

    private fun randomString(bytes: Int): String {
        val b = ByteArray(bytes).also { SecureRandom().nextBytes(it) }
        return Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}

class GoogleAuthException(message: String) : Exception(message)
