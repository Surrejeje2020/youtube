package io.github.surrejeje2020.iscrizioni.data

import android.content.Context
import io.github.surrejeje2020.iscrizioni.db.AppDatabase
import io.github.surrejeje2020.iscrizioni.db.SuggestionRunEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Un canale proposto da Claude (Fase 10: non ancora verificato su YouTube). */
data class Suggestion(
    val name: String,
    val handle: String,
    val url: String,
    val reason: String,
    val searchQuery: String,
    val kind: String,
)

/**
 * Fase 10: chiede a Claude canali nuovi a partire dalle iscrizioni.
 * Chiamata diretta alla Messages API (come la prova della chiave), con output JSON vincolato da uno schema.
 */
class SuggestionsRepository private constructor(context: Context) {
    private val ctx = context.applicationContext
    private val db = AppDatabase.get(ctx)
    private val settings = SettingsStore(ctx)

    val runs = db.suggestions().all()

    /** Genera e salva una generazione (anche se fallisce, con l'errore). Restituisce l'id salvato. */
    suspend fun generate(onProgress: (String) -> Unit): Long {
        val model = settings.suggestionsModel.first()
        val run = try {
            val anthropicKey = SecretStore(ctx).flow(ApiKey.Anthropic).first()
                ?: throw SuggestionException("Manca la chiave Anthropic: salvala in Impostazioni.")
            val youtubeKey = SecretStore(ctx).flow(ApiKey.YouTube).first()
                ?: throw SuggestionException("Manca la chiave YouTube: salvala in Impostazioni.")
            val me = settings.myChannel.first() ?: throw SuggestionException("Manca il tuo canale in Impostazioni.")

            onProgress("Leggo le tue iscrizioni…")
            val subs = YouTubeApi.subscriptions(youtubeKey, me.id)
            val titles = db.videos().titlesNewestFirst().groupBy({ it.channelId }, { it.title })
            val prompt = buildPrompt(subs, titles)

            onProgress("Claude sta pensando ai suggerimenti (di solito meno di un minuto)…")
            val reply = callClaude(anthropicKey, model, prompt)
            SuggestionRunEntity(
                createdAt = System.currentTimeMillis(), model = reply.model,
                inputTokens = reply.inputTokens, outputTokens = reply.outputTokens,
                costUsd = estimateCost(reply.model, reply.inputTokens, reply.outputTokens),
                resultJson = reply.json, error = null,
            )
        } catch (e: SuggestionException) {
            failed(model, e.message ?: "Errore.")
        } catch (e: YouTubeException) {
            failed(model, e.message ?: "Errore YouTube.")
        } catch (e: IOException) {
            failed(model, "Nessuna connessione o risposta troppo lenta: riprova.")
        } catch (e: Exception) {
            failed(model, "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
        }
        run.error?.let { ErrorLog.add("Suggerimenti", it) }
        return db.suggestions().insert(run)
    }

    private fun failed(model: String, message: String) = SuggestionRunEntity(
        createdAt = System.currentTimeMillis(), model = model, inputTokens = 0, outputTokens = 0,
        costUsd = null, resultJson = null, error = message,
    )

    private fun buildPrompt(subs: List<YouTubeApi.Subscription>, titles: Map<String, List<String>>): String = buildString {
        appendLine("Ecco i canali YouTube che seguo (${subs.size}). Per ognuno: nome, inizio della descrizione e alcuni titoli recenti.")
        appendLine()
        subs.forEach { s ->
            append("- ").append(s.title)
            val desc = s.description.replace(Regex("\\s+"), " ").trim().take(160)
            if (desc.isNotEmpty()) append(" — ").append(desc)
            val recent = titles[s.channelId].orEmpty().take(3)
            if (recent.isNotEmpty()) append(" — titoli recenti: ").append(recent.joinToString("; ") { "«$it»" })
            appendLine()
        }
        appendLine()
        append(
            "Proponimi circa 15 canali YouTube che non sono in questo elenco. Circa metà simili ai miei gusti; " +
                "l'altra metà fuori dalla mia bolla, ma comunque vicini a quello che mi piace, che difficilmente " +
                "l'algoritmo di YouTube mi proporrebbe. Solo canali reali e ancora attivi, " +
                "con video lunghi (podcast, conversazioni, approfondimenti), non canali di soli Shorts."
        )
    }

    private data class Reply(val model: String, val inputTokens: Int, val outputTokens: Int, val json: String)

    private suspend fun callClaude(apiKey: String, model: String, prompt: String): Reply = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("model", model)
            .put("max_tokens", 16000)
            .put("system", SYSTEM_PROMPT)
            .put("output_config", JSONObject().put("effort", "high").put("format", JSONObject().put("type", "json_schema").put("schema", SCHEMA)))
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        val headers = mutableMapOf(
            "x-api-key" to apiKey,
            "anthropic-version" to "2026-10-21",
            "content-type" to "application/json",
        )
        // Se i filtri di sicurezza rifiutano la richiesta, l'API la ripete da sola su un modello di riserva.
        if (model in MODELS_WITH_FALLBACK) {
            payload.put("fallbacks", "default")
            headers["anthropic-beta"] = "server-side-fallback-2026-07-01"
        }
        val (code, body) = post(URL("https://api.anthropic.com/v1/messages"), headers, payload.toString())
        if (code != 200) throw SuggestionException(describeError(code, body))
        val json = JSONObject(body)
        when (json.optString("stop_reason")) {
            "refusal" -> throw SuggestionException("Claude ha rifiutato la richiesta. Riprova più tardi.")
            "max_tokens" -> throw SuggestionException("La risposta di Claude è stata troncata: riprova.")
        }
        val content = json.optJSONArray("content") ?: JSONArray()
        val text = buildString {
            for (i in 0 until content.length()) {
                val block = content.optJSONObject(i) ?: continue
                if (block.optString("type") == "text") append(block.optString("text"))
            }
        }
        val parsed = runCatching { JSONObject(text) }.getOrNull()?.takeIf { it.has("suggestions") }
            ?: throw SuggestionException("Risposta di Claude non leggibile.")
        val usage = json.optJSONObject("usage")
        Reply(
            model = json.optString("model").ifEmpty { model },
            inputTokens = usage?.optInt("input_tokens") ?: 0,
            outputTokens = usage?.optInt("output_tokens") ?: 0,
            json = parsed.toString(),
        )
    }

    private fun post(url: URL, headers: Map<String, String>, body: String): Pair<Int, String> {
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 5 * 60_000
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            conn.disconnect()
        }
    }

    private fun describeError(code: Int, body: String): String {
        val error = runCatching { JSONObject(body).getJSONObject("error") }.getOrNull()
        val type = error?.optString("type").orEmpty()
        return when {
            code == 401 || type == "authentication_error" -> "Chiave Anthropic non valida."
            code == 402 || type == "billing_error" -> "Problema di fatturazione: controlla il credito su console.anthropic.com."
            code == 404 || type == "not_found_error" -> "Modello non trovato: controlla il nome in Impostazioni > Suggerimenti."
            code == 429 -> "Troppe richieste o limite di spesa raggiunto: riprova più tardi."
            code >= 500 -> "Il servizio Anthropic non risponde ora: riprova tra poco."
            else -> "Errore $code: ${error?.optString("message").orEmpty().ifEmpty { type }}"
        }
    }

    companion object {
        private val MODELS_WITH_FALLBACK = setOf(
            "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5", "claude-fable-5-2", "claude-fable-5-1",
        )

        /** Prezzi in dollari per milione di token (ingresso, uscita), per stimare il costo. */
        private val PRICES = mapOf(
            "claude-fable-5-2" to (8.0 to 40.0),
            "claude-fable-5-1" to (10.0 to 50.0),
            "claude-opus-5-5" to (4.0 to 20.0),
            "claude-opus-5" to (5.0 to 25.0),
            "claude-opus-4-8" to (5.0 to 25.0),
            "claude-sonnet-5-5" to (2.0 to 10.0),
            "claude-sonnet-5" to (2.0 to 10.0),
            "claude-haiku-5-5" to (0.10 to 0.50),
        )

        fun estimateCost(model: String, input: Int, output: Int): Double? =
            PRICES[model]?.let { (inP, outP) -> input * inP / 1_000_000 + output * outP / 1_000_000 }

        private const val SYSTEM_PROMPT =
            "Aiuti una persona a scoprire canali YouTube nuovi, fuori dalla bolla dell'algoritmo. " +
                "Ricevi l'elenco dei canali che segue e proponi canali che non segue ancora. " +
                "Ogni proposta deve essere un canale reale che conosci con sicurezza. Scrivi handle e url " +
                "solo se sei sicuro che siano esatti, altrimenti lascia la stringa vuota: un handle inventato è peggio " +
                "di nessun handle. Il motivo è una sola frase in italiano che lega il canale ai gusti della persona. " +
                "search_query è la ricerca da fare su YouTube per trovare quel canale. " +
                "kind è \"simile\" o \"fuori dalla bolla\". Non proporre canali già presenti nell'elenco."

        private val SCHEMA: JSONObject = JSONObject(
            """
            {
              "type": "object",
              "properties": {
                "suggestions": {
                  "type": "array",
                  "items": {
                    "type": "object",
                    "properties": {
                      "name": {"type": "string"},
                      "handle": {"type": "string"},
                      "url": {"type": "string"},
                      "reason": {"type": "string"},
                      "search_query": {"type": "string"},
                      "kind": {"type": "string", "enum": ["simile", "fuori dalla bolla"]}
                    },
                    "required": ["name", "handle", "url", "reason", "search_query", "kind"],
                    "additionalProperties": false
                  }
                }
              },
              "required": ["suggestions"],
              "additionalProperties": false
            }
            """.trimIndent()
        )

        /** Le proposte salvate in una generazione. */
        fun parse(resultJson: String?): List<Suggestion> {
            val arr = resultJson?.let { runCatching { JSONObject(it).optJSONArray("suggestions") }.getOrNull() } ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                Suggestion(
                    name = o.optString("name"), handle = o.optString("handle"), url = o.optString("url"),
                    reason = o.optString("reason"), searchQuery = o.optString("search_query"), kind = o.optString("kind"),
                )
            }
        }

        @Volatile private var instance: SuggestionsRepository? = null
        fun get(context: Context): SuggestionsRepository = instance ?: synchronized(this) {
            instance ?: SuggestionsRepository(context).also { instance = it }
        }
    }
}

class SuggestionException(message: String) : Exception(message)
