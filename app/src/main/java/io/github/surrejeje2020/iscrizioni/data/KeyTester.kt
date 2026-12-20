package io.github.surrejeje2020.iscrizioni.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Esito di una prova: ok oppure un messaggio leggibile. */
data class TestResult(val ok: Boolean, val message: String)

/** Una chiamata minima per capire se una chiave funziona. */
object KeyTester {

    suspend fun test(key: ApiKey, value: String): TestResult = withContext(Dispatchers.IO) {
        try {
            when (key) {
                ApiKey.YouTube -> testYouTube(value)
                ApiKey.Anthropic -> testAnthropic(value)
            }
        } catch (e: IOException) {
            TestResult(false, "No connection: check the network and try again.")
        } catch (e: Exception) {
            TestResult(false, "Unexpected error: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** channels.list su un canale noto (Google for Developers): costa 1 unità di quota. */
    private fun testYouTube(apiKey: String): TestResult {
        val url = URL(
            "https://www.googleapis.com/youtube/v3/channels?part=snippet&id=UC_x5XG1OV2P6uZZ5FSM9Ttw&key=" +
                URLEncoder.encode(apiKey, "UTF-8")
        )
        val (code, body) = request(url)
        if (code == 200) {
            val title = JSONObject(body).optJSONArray("items")?.optJSONObject(0)
                ?.optJSONObject("snippet")?.optString("title")
            return TestResult(true, if (title.isNullOrEmpty()) "OK" else "OK (read channel \"$title\")")
        }
        val error = runCatching { JSONObject(body).getJSONObject("error") }.getOrNull()
        val reasons = buildSet {
            error?.optJSONArray("details")?.forEachObject { add(it.optString("reason")) }
            error?.optJSONArray("errors")?.forEachObject { add(it.optString("reason")) }
        }
        val message = when {
            "API_KEY_INVALID" in reasons -> "Invalid key: check you copied all of it."
            "SERVICE_DISABLED" in reasons || "accessNotConfigured" in reasons ->
                "The YouTube Data API is not enabled in this key's Google Cloud project."
            "quotaExceeded" in reasons || "RATE_LIMIT_EXCEEDED" in reasons ->
                "Daily quota used up: try again tomorrow."
            reasons.any { it.startsWith("API_KEY_") && it.endsWith("_BLOCKED") } ->
                "The key has restrictions that block this request: check them in Google Cloud."
            else -> "Error $code: ${error?.optString("message").orEmpty().ifEmpty { "risposta inattesa" }}"
        }
        return TestResult(false, message)
    }

    /** Una richiesta Messages da pochissimi token. */
    private fun testAnthropic(apiKey: String): TestResult {
        val payload = JSONObject()
            .put("model", "claude-opus-5-5")
            .put("max_tokens", 64)
            .put("output_config", JSONObject().put("effort", "low"))
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Reply only: ok")))
        val (code, body) = request(
            URL("https://api.anthropic.com/v1/messages"),
            headers = mapOf(
                "x-api-key" to apiKey,
                "anthropic-version" to "2026-10-21",
                "content-type" to "application/json",
            ),
            body = payload.toString(),
        )
        if (code == 200) return TestResult(true, "OK")
        val type = runCatching { JSONObject(body).getJSONObject("error").optString("type") }.getOrDefault("")
        val message = when {
            code == 401 || type == "authentication_error" -> "Invalid key: check you copied all of it."
            code == 402 || type == "billing_error" -> "Billing problem: check your credit at console.anthropic.com."
            code == 403 || type == "permission_error" -> "The key lacks permission for this request."
            code == 404 -> "The model is not available for this key."
            code == 429 -> "Too many requests or spend limit reached: try again later."
            code >= 500 -> "The Anthropic service is not responding: try again soon."
            else -> "Error $code${if (type.isNotEmpty()) " ($type)" else ""}."
        }
        return TestResult(false, message)
    }

    private fun request(url: URL, headers: Map<String, String> = emptyMap(), body: String? = null): Pair<Int, String> {
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            conn.disconnect()
        }
    }

    private inline fun JSONArray.forEachObject(action: (JSONObject) -> Unit) {
        for (i in 0 until length()) optJSONObject(i)?.let(action)
    }
}
