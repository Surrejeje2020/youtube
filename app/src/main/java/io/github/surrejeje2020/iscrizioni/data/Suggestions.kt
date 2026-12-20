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
                ?: throw SuggestionException("Anthropic key missing: save it in Settings.")
            val youtubeKey = SecretStore(ctx).flow(ApiKey.YouTube).first()
                ?: throw SuggestionException("YouTube key missing: save it in Settings.")
            val me = settings.myChannel.first() ?: throw SuggestionException("Your channel is missing in Settings.")

            onProgress("Reading your subscriptions…")
            val subs = YouTubeApi.subscriptions(youtubeKey, me.id)
            val titles = db.videos().titlesNewestFirst().groupBy({ it.channelId }, { it.title })
            val previous = db.suggestions().allNow().flatMap { parse(it.resultJson).map { s -> s.name } }
            val discardedTitles = db.suggestions().discardedNow().map { it.title }
            val prompt = buildPrompt(subs, titles, (previous + discardedTitles).map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() })

            onProgress("Claude is thinking about suggestions (usually under a minute)…")
            val reply = callClaude(anthropicKey, model, prompt)
            SuggestionRunEntity(
                createdAt = System.currentTimeMillis(), model = reply.model,
                inputTokens = reply.inputTokens, outputTokens = reply.outputTokens,
                costUsd = estimateCost(reply.model, reply.inputTokens, reply.outputTokens),
                resultJson = reply.json, error = null, automatic = automatic,
            )
        } catch (e: SuggestionException) {
            failed(model, e.message ?: "Error.", automatic)
        } catch (e: YouTubeException) {
            failed(model, e.message ?: "YouTube error.", automatic)
        } catch (e: IOException) {
            failed(model, "No connection or the reply was too slow: try again.", automatic)
        } catch (e: Exception) {
            failed(model, "${e.javaClass.simpleName}: ${e.message.orEmpty()}", automatic)
        }
        run.error?.let { ErrorLog.add("Discover", it) }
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
                ?: throw SuggestionException("YouTube key missing: save it in Settings.")
            val start = QuotaTracker.sessionUnits
            val subscribed = db.channels().allNow().map { it.id }.toSet()
            val discarded = db.suggestions().discardedIds().toSet()
            var notFound = 0
            var alreadyFollowed = 0
            var alreadyDiscarded = 0
            var skipped = 0
            val found = linkedMapOf<String, Suggestion>()
            suggestions.forEachIndexed { i, s ->
                onProgress("Looking up the suggested channels on YouTube: ${i + 1} of ${suggestions.size}")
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
            onProgress("Preparing cards…")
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
                append("${suggestions.size} suggestions: ${cards.size} found on YouTube")
                if (notFound > 0) append(", $notFound not found")
                if (alreadyFollowed > 0) append(", $alreadyFollowed already followed")
                if (alreadyDiscarded > 0) append(", $alreadyDiscarded already dismissed")
                if (skipped > 0) append(", $skipped not looked up (quota cap)")
                append(" · ${QuotaTracker.sessionUnits - start} quota units")
            }
        } catch (e: SuggestionException) {
            "Verification failed: ${e.message}"
        } catch (e: YouTubeException) {
            "Verification failed: ${e.message}"
        } catch (e: IOException) {
            "Verification failed: no connection."
        }
        if (note.startsWith("Verification failed")) ErrorLog.add("Discover", note)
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
        appendLine("These are the YouTube channels I follow (${subs.size}). For each: name, start of the description and a few recent titles.")
        appendLine()
        subs.forEach { s ->
            append("- ").append(s.title)
            val desc = s.description.replace(Regex("\\s+"), " ").trim().take(160)
            if (desc.isNotEmpty()) append(" — ").append(desc)
            val recent = titles[s.channelId].orEmpty().take(3)
            if (recent.isNotEmpty()) append(" — recent titles: ").append(recent.joinToString("; ") { "«$it»" })
            appendLine()
        }
        appendLine()
        append(
            "Suggest about 15 YouTube channels that are not in this list. About half similar to my taste; " +
                "the other half outside my bubble, but still close to what I like, that " +
                "YouTube's algorithm would hardly suggest. Only real channels that are still active, " +
                "with long videos (podcasts, conversations, deep dives), not Shorts-only channels."
        )
        if (alreadyProposed.isNotEmpty()) {
            appendLine()
            appendLine()
            append("You already suggested these channels before, or I dismissed them: do not suggest them again. ")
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
            "refusal" -> throw SuggestionException("Claude declined the request. Try again later.")
            "max_tokens" -> throw SuggestionException("Claude's reply was cut off: try again.")
        }
        val content = json.optJSONArray("content") ?: JSONArray()
        val text = buildString {
            for (i in 0 until content.length()) {
                val block = content.optJSONObject(i) ?: continue
                if (block.optString("type") == "text") append(block.optString("text"))
            }
        }
        val parsed = runCatching { JSONObject(text) }.getOrNull()?.takeIf { it.has("suggestions") }
            ?: throw SuggestionException("Claude's reply could not be read.")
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
            code == 401 || type == "authentication_error" -> "Invalid Anthropic key."
            code == 402 || type == "billing_error" -> "Billing problem: check your credit at console.anthropic.com."
            code == 404 || type == "not_found_error" -> "Model not found: check the name in Settings > Discover."
            code == 429 -> "Too many requests or spend limit reached: try again later."
            code >= 500 -> "The Anthropic service is not responding: try again soon."
            else -> "Error $code: ${error?.optString("message").orEmpty().ifEmpty { type }}"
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
            "You help a person discover new YouTube channels, outside the algorithm's bubble. " +
                "You get the list of channels they follow and suggest channels they do not follow yet. " +
                "Each suggestion must be a real channel you know for sure. Write handle and url " +
                "only if you are sure they are exact, otherwise leave the string empty: an invented handle is worse " +
                "than no handle. The reason is one sentence in English that ties the channel to the person's taste. " +
                "search_query is the YouTube search that finds that channel. " +
                "kind is \"similar\" or \"outside the bubble\". Do not suggest channels already in the list."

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
                      "kind": {"type": "string", "enum": ["similar", "outside the bubble"]}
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
