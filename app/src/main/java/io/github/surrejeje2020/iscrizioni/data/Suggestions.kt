package io.github.surrejeje2020.iscrizioni.data

import android.content.Context
import io.github.surrejeje2020.iscrizioni.db.AppDatabase
import io.github.surrejeje2020.iscrizioni.db.DiscardedChannelEntity
import io.github.surrejeje2020.iscrizioni.db.SuggestionCardEntity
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
    suspend fun generate(automatic: Boolean = false, onProgress: (String) -> Unit): Long {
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
            val previous = db.suggestions().allNow().flatMap { parse(it.resultJson).map { s -> s.name } }
            val discardedTitles = db.suggestions().discardedNow().map { it.title }
            val prompt = buildPrompt(subs, titles, (previous + discardedTitles).map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() })

            onProgress("Claude sta pensando ai suggerimenti (di solito meno di un minuto)…")
            val reply = callClaude(anthropicKey, model, prompt)
            SuggestionRunEntity(
                createdAt = System.currentTimeMillis(), model = reply.model,
                inputTokens = reply.inputTokens, outputTokens = reply.outputTokens,
                costUsd = estimateCost(reply.model, reply.inputTokens, reply.outputTokens),
                resultJson = reply.json, error = null, automatic = automatic,
            )
        } catch (e: SuggestionException) {
            failed(model, e.message ?: "Errore.", automatic)
        } catch (e: YouTubeException) {
            failed(model, e.message ?: "Errore YouTube.", automatic)
        } catch (e: IOException) {
            failed(model, "Nessuna connessione o risposta troppo lenta: riprova.", automatic)
        } catch (e: Exception) {
            failed(model, "${e.javaClass.simpleName}: ${e.message.orEmpty()}", automatic)
        }
        run.error?.let { ErrorLog.add("Suggerimenti", it) }
        val id = db.suggestions().insert(run)
        if (run.error == null) verify(id, onProgress)
        return id
    }

    /**
     * Fase 11: cerca su YouTube ogni canale proposto e ne fa una scheda.
     * Prima l'ID o l'@handle (1 unità), poi, solo se serve, una ricerca (100 unità), entro [VERIFY_QUOTA_CAP].
     * Scarta i canali non trovati, già seguiti, già scartati o doppi.
     */
    suspend fun verify(runId: Long, onProgress: (String) -> Unit) {
        val run = db.suggestions().run(runId) ?: return
        val suggestions = parse(run.resultJson)
        val note = try {
            val key = SecretStore(ctx).flow(ApiKey.YouTube).first()
                ?: throw SuggestionException("Manca la chiave YouTube: salvala in Impostazioni.")
            val start = QuotaTracker.sessionUnits
            val subscribed = db.channels().allNow().map { it.id }.toSet()
            val discarded = db.suggestions().discardedIds().toSet()
            var notFound = 0
            var alreadyFollowed = 0
            var alreadyDiscarded = 0
            var skipped = 0
            val found = linkedMapOf<String, Suggestion>()
            suggestions.forEachIndexed { i, s ->
                onProgress("Cerco su YouTube i canali proposti: ${i + 1} di ${suggestions.size}")
                val id = Regex("UC[A-Za-z0-9_-]{22}").find(s.url)?.value
                    ?: handleOf(s)?.let { YouTubeApi.channelIdForHandle(key, it) }
                    ?: if (QuotaTracker.sessionUnits - start + 100 <= VERIFY_QUOTA_CAP) {
                        YouTubeApi.searchChannel(key, s.name.ifBlank { s.searchQuery })
                    } else {
                        skipped++
                        return@forEachIndexed
                    }
                when {
                    id == null -> notFound++
                    id in subscribed -> alreadyFollowed++
                    id in discarded -> alreadyDiscarded++
                    id !in found -> found[id] = s
                }
            }
            onProgress("Preparo le schede…")
            val infos = found.keys.toList().chunked(50).flatMap { YouTubeApi.channelsByIds(key, it) }.associateBy { it.id }
            val recent = infos.keys.associateWith { YouTubeApi.latestLongUploads(key, it, 3).map { r -> r.id } }
            val titles = recent.values.flatten().chunked(50).flatMap { YouTubeApi.videos(key, it) }.associate { it.id to it.title }
            val cards = found.mapNotNull { (id, s) ->
                val info = infos[id] ?: return@mapNotNull null
                SuggestionCardEntity(
                    runId = runId, channelId = id, title = info.title, avatarUrl = info.avatarUrl,
                    subscribers = info.subscribers, reason = s.reason, kind = s.kind,
                    recentTitles = recent[id].orEmpty().mapNotNull { titles[it] }.joinToString("\n"),
                )
            }
            db.suggestions().insertCards(cards)
            buildString {
                append("${suggestions.size} proposte: ${cards.size} trovate su YouTube")
                if (notFound > 0) append(", $notFound non trovate")
                if (alreadyFollowed > 0) append(", $alreadyFollowed già seguite")
                if (alreadyDiscarded > 0) append(", $alreadyDiscarded già scartate")
                if (skipped > 0) append(", $skipped non cercate (tetto di quota)")
                append(" · ${QuotaTracker.sessionUnits - start} unità di quota")
            }
        } catch (e: SuggestionException) {
            "Verifica non riuscita: ${e.message}"
        } catch (e: YouTubeException) {
            "Verifica non riuscita: ${e.message}"
        } catch (e: IOException) {
            "Verifica non riuscita: nessuna connessione."
        }
        if (note.startsWith("Verifica non riuscita")) ErrorLog.add("Suggerimenti", note)
        db.suggestions().setVerifyNote(runId, note)
    }

    fun cards(runId: Long) = db.suggestions().cards(runId)
    val discarded = db.suggestions().discarded()

    suspend fun discard(card: SuggestionCardEntity) =
        db.suggestions().discard(DiscardedChannelEntity(card.channelId, card.title, System.currentTimeMillis()))

    suspend fun restore(channelId: String) = db.suggestions().restore(channelId)

    private fun handleOf(s: Suggestion): String? =
        s.handle.trim().takeIf { it.isNotEmpty() }
            ?: Regex("youtube\\.com/@([A-Za-z0-9._-]+)").find(s.url)?.groupValues?.get(1)

    private fun failed(model: String, message: String, automatic: Boolean) = SuggestionRunEntity(
        createdAt = System.currentTimeMillis(), model = model, inputTokens = 0, outputTokens = 0,
        costUsd = null, resultJson = null, error = message, automatic = automatic,
    )

    /** Quante schede nuove ha prodotto una generazione (per la notifica). */
    suspend fun visibleCardCount(runId: Long) = db.suggestions().visibleCardCount(runId)

    /** Quando è stata fatta l'ultima generazione riuscita (per la cadenza mensile). */
    suspend fun lastSuccessfulRunAt(): Long? = db.suggestions().allNow().firstOrNull { it.error == null }?.createdAt

    private fun buildPrompt(
        subs: List<YouTubeApi.Subscription>,
        titles: Map<String, List<String>>,
        alreadyProposed: List<String>,
    ): String = buildString {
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
        if (alreadyProposed.isNotEmpty()) {
            appendLine()
            appendLine()
            append("Questi canali me li hai già proposti in passato, o li ho scartati: non riproporli. ")
            append(alreadyProposed.take(300).joinToString("; "))
        }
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
        /** Tetto di quota YouTube per la verifica di una generazione: al massimo 15 ricerche da 100 unità più le altre chiamate. */
        const val VERIFY_QUOTA_CAP = 1600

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
