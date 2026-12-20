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
            TestResult(false, "Nessuna connessione: controlla la rete e riprova.")
        } catch (e: Exception) {
            TestResult(false, "Errore inatteso: ${e.message ?: e.javaClass.simpleName}")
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
            return TestResult(true, if (title.isNullOrEmpty()) "OK" else "OK (letto il canale \"$title\")")
        }
        val error = runCatching { JSONObject(body).getJSONObject("error") }.getOrNull()
        val reasons = buildSet {
            error?.optJSONArray("details")?.forEachObject { add(it.optString("reason")) }
            error?.optJSONArray("errors")?.forEachObject { add(it.optString("reason")) }
        }
        val message = when {
            "API_KEY_INVALID" in reasons -> "Chiave non valida: ricontrolla di averla copiata tutta."
            "SERVICE_DISABLED" in reasons || "accessNotConfigured" in reasons ->
                "La YouTube Data API non è abilitata nel progetto Google Cloud di questa chiave."
            "quotaExceeded" in reasons || "RATE_LIMIT_EXCEEDED" in reasons ->
                "Quota giornaliera esaurita: riprova domani."
            reasons.any { it.startsWith("API_KEY_") && it.endsWith("_BLOCKED") } ->
                "La chiave ha restrizioni che bloccano questa richiesta: controllale in Google Cloud."
            else -> "Errore $code: ${error?.optString("message").orEmpty().ifEmpty { "risposta inattesa" }}"
        }
        return TestResult(false, message)
    }

    /** Una richiesta Messages da pochissimi token. */
    private fun testAnthropic(apiKey: String): TestResult {
        val payload = JSONObject()
            .put("model", "claude-opus-5-5")
            .put("max_tokens", 64)
            .put("output_config", JSONObject().put("effort", "low"))
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", "Rispondi solo: ok")))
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
            code == 401 || type == "authentication_error" -> "Chiave non valida: ricontrolla di averla copiata tutta."
            code == 402 || type == "billing_error" -> "Problema di fatturazione: controlla il credito su console.anthropic.com."
            code == 403 || type == "permission_error" -> "La chiave non ha i permessi per questa richiesta."
            code == 404 -> "Il modello non è disponibile per questa chiave."
            code == 429 -> "Troppe richieste o limite di spesa raggiunto: riprova più tardi."
            code >= 500 -> "Il servizio Anthropic non risponde ora: riprova tra poco."
            else -> "Errore $code${if (type.isNotEmpty()) " ($type)" else ""}."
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
