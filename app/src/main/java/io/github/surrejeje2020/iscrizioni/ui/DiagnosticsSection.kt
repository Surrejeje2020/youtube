package io.github.surrejeje2020.iscrizioni.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.text.font.FontFamily
import io.github.surrejeje2020.iscrizioni.BuildConfig
import io.github.surrejeje2020.iscrizioni.data.ErrorLog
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

/** Versione, ultimo aggiornamento, quota usata oggi, verifica Shorts e log degli errori. */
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
                val key = SecretStore(context).flow(ApiKey.YouTube).first() ?: error("YouTube key missing.")
                val channel = SettingsStore(context).myChannel.first() ?: error("Your channel is missing.")
                val before = QuotaTracker.sessionUnits
                shortsCheck(key, channel.id) { progress = it } +
                    "\nQuota used by the check: ${QuotaTracker.sessionUnits - before} units."
            } catch (e: java.io.IOException) {
                "No connection: check the network and try again."
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
            progress = null
            running = false
        }
    }

    val lastSync by remember { SettingsStore(context) }.lastSync.collectAsState(initial = null)
    Text("Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodyLarge)
    Text(
        lastSync?.let { "Last refresh: ${timeAgo(java.time.Instant.ofEpochMilli(it.at))}, ${it.units} quota units" }
            ?: "No refresh yet.",
        style = MaterialTheme.typography.bodyLarge,
    )
    Spacer(Modifier.height(8.dp))
    Text("YouTube quota used today (estimate): $used of 10,000 units", style = MaterialTheme.typography.bodyLarge)
    Text("Resets at midnight Pacific time (9 am in Italy).", style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(12.dp))
    OutlinedButton(onClick = ::runCheck, enabled = !running) { Text(if (running) "Checking…" else "Shorts check") }
    progress?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    report?.let {
        Spacer(Modifier.height(8.dp))
        SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
    Spacer(Modifier.height(20.dp))
    ErrorLogView()
}

/** Gli ultimi errori, dal più recente, con i tasti Copia e Svuota. */
@Composable
private fun ErrorLogView() {
    val context = LocalContext.current
    val lines by ErrorLog.lines.collectAsState()
    var copied by remember { mutableStateOf(false) }
    Text(
        if (lines.isEmpty()) "Error log: empty" else "Error log: ${lines.size} lines",
        style = MaterialTheme.typography.bodyLarge,
    )
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            enabled = lines.isNotEmpty(),
            onClick = {
                val text = "Iscrizioni ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}), " +
                    "Android ${Build.VERSION.RELEASE}\n" + lines.joinToString("\n")
                val cm = context.getSystemService(ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("Iscrizioni log", text))
                copied = true
            },
        ) { Text(if (copied) "Copied" else "Copy log") }
        OutlinedButton(enabled = lines.isNotEmpty(), onClick = { ErrorLog.clear(); copied = false }) { Text("Clear") }
    }
    if (lines.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        SelectionContainer {
            Text(
                lines.takeLast(20).reversed().joinToString("\n"),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
        }
        if (lines.size > 20) {
            Text(
                "Showing the last 20; \"Copy log\" copies them all.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
                onProgress("Channels checked: $done of ${subs.size}")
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
        appendLine("Channels checked: ${subs.size} ($withShorts of them post Shorts).")
        appendLine("Long videos checked: ${results.sumOf { it.long.size }}.")
        if (leaked.isEmpty()) {
            appendLine("✓ No Shorts in the long-video playlist.")
        } else {
            appendLine("✗ Shorts found in the long-video playlist: ${leaked.size}")
            leaked.take(10).forEach { (ch, id) -> appendLine("  • $ch: youtu.be/$id") }
        }
        if (short.isEmpty()) {
            append("✓ No long videos under 3 minutes in channels with Shorts.")
        } else {
            appendLine("Long videos under 3 minutes (check by hand): ${short.size}")
            short.take(10).forEach { append("  • ${it.channelTitle}: ${it.title} (${formatDuration(it.durationSeconds)}) youtu.be/${it.id}\n") }
        }
    }.trimEnd()
}
