package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.surrejeje2020.iscrizioni.data.ApiKey
import io.github.surrejeje2020.iscrizioni.data.QuotaTracker
import io.github.surrejeje2020.iscrizioni.data.SecretStore
import io.github.surrejeje2020.iscrizioni.data.SettingsStore
import io.github.surrejeje2020.iscrizioni.data.YouTubeApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Quota usata oggi e verifica che la playlist UULF escluda gli Shorts. */
@Composable
fun DiagnosticsSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val used by QuotaTracker.usedToday.collectAsState(initial = 0)
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<String?>(null) }

    fun runCheck() {
        running = true
        report = null
        scope.launch {
            report = try {
                val key = SecretStore(context).flow(ApiKey.YouTube).first() ?: error("Manca la chiave YouTube.")
                val channel = SettingsStore(context).myChannel.first() ?: error("Manca il tuo canale.")
                val before = QuotaTracker.sessionUnits
                shortsCheck(key, channel.id) { progress = it } +
                    "\nQuota usata dalla verifica: ${QuotaTracker.sessionUnits - before} unità."
            } catch (e: java.io.IOException) {
                "Nessuna connessione: controlla la rete e riprova."
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
            progress = null
            running = false
        }
    }

    Text("Quota YouTube usata oggi (stima): $used su 10.000 unità", style = MaterialTheme.typography.bodyLarge)
    Text("Si azzera a mezzanotte, ora del Pacifico (le 9 in Italia).", style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(12.dp))
    OutlinedButton(onClick = ::runCheck, enabled = !running) { Text(if (running) "Verifica in corso…" else "Verifica Shorts") }
    progress?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    report?.let {
        Spacer(Modifier.height(8.dp))
        SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

/**
 * Per ogni canale confronta gli ultimi video della playlist dei video lunghi (UULF) con gli ultimi Shorts (UUSH):
 * un video presente in entrambe sarebbe uno Short che passa il filtro. Segnala anche i video "lunghi" ≤ 3 minuti.
 */
private suspend fun shortsCheck(key: String, myChannelId: String, onProgress: (String) -> Unit): String = coroutineScope {
    val subs = YouTubeApi.subscriptions(key, myChannelId)
    val gate = Semaphore(8)
    var done = 0
    data class PerChannel(val title: String, val long: List<YouTubeApi.VideoRef>, val shorts: Set<String>)
    val results = subs.map { sub ->
        async {
            gate.withPermit {
                val long = YouTubeApi.latestLongUploads(key, sub.channelId, 10)
                val shorts = YouTubeApi.latestShorts(key, sub.channelId, 50).map { it.id }.toSet()
                done++
                onProgress("Canali controllati: $done di ${subs.size}")
                PerChannel(sub.title, long, shorts)
            }
        }
    }.awaitAll()

    val withShorts = results.count { it.shorts.isNotEmpty() }
    val leaked = results.flatMap { r -> r.long.filter { it.id in r.shorts }.map { r.title to it.id } }

    // Durata dei video "lunghi" dei canali che pubblicano Shorts: i più a rischio.
    val suspectIds = results.filter { it.shorts.isNotEmpty() }.flatMap { r -> r.long.map { it.id } }
    val short = suspectIds.chunked(50).flatMap { YouTubeApi.videos(key, it) }.filter { it.durationSeconds in 1..180 }

    buildString {
        appendLine("Canali controllati: ${subs.size} (di cui $withShorts pubblicano Shorts).")
        appendLine("Video lunghi controllati: ${results.sumOf { it.long.size }}.")
        if (leaked.isEmpty()) {
            appendLine("✓ Nessuno Short nella playlist dei video lunghi.")
        } else {
            appendLine("✗ Shorts trovati nella playlist dei video lunghi: ${leaked.size}")
            leaked.take(10).forEach { (ch, id) -> appendLine("  • $ch: youtu.be/$id") }
        }
        if (short.isEmpty()) {
            append("✓ Nessun video lungo sotto i 3 minuti nei canali con Shorts.")
        } else {
            appendLine("Video lunghi sotto i 3 minuti (da controllare a mano): ${short.size}")
            short.take(10).forEach { append("  • ${it.channelTitle}: ${it.title} (${formatDuration(it.durationSeconds)}) youtu.be/${it.id}\n") }
        }
    }.trimEnd()
}
