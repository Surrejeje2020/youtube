package io.github.surrejeje2020.iscrizioni.ui

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import io.github.surrejeje2020.iscrizioni.db.SuggestionCardEntity
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.surrejeje2020.iscrizioni.data.SettingsStore
import io.github.surrejeje2020.iscrizioni.data.SuggestionsRepository
import io.github.surrejeje2020.iscrizioni.data.Subscriptions
import io.github.surrejeje2020.iscrizioni.db.SuggestionRunEntity
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Tiene viva la generazione anche se si cambia scheda. */
class SuggestionsViewModel(app: Application) : AndroidViewModel(app) {
    val repo = SuggestionsRepository.get(app)
    val model = SettingsStore(app).suggestionsModel
    var progress by mutableStateOf<String?>(null)
        private set
    var selectedId by mutableStateOf<Long?>(null)

    fun generate() {
        if (progress != null) return
        progress = "Preparing…"
        viewModelScope.launch {
            selectedId = repo.generate { progress = it }
            progress = null
        }
    }

    /** Per le generazioni fatte prima della verifica (build 25). */
    fun verify(runId: Long) {
        if (progress != null) return
        progress = "Preparing…"
        viewModelScope.launch {
            repo.verify(runId) { progress = it }
            progress = null
        }
    }

    /** Schede con un'iscrizione in corso. */
    var subscribing by mutableStateOf(emptySet<String>())
        private set

    fun subscribe(card: SuggestionCardEntity) {
        if (card.channelId in subscribing) return
        subscribing = subscribing + card.channelId
        viewModelScope.launch {
            val error = Subscriptions.subscribe(getApplication(), card.channelId, card.title, card.avatarUrl)
            subscribing = subscribing - card.channelId
            android.widget.Toast.makeText(
                getApplication(),
                error ?: "Subscribed to ${card.title}: it's in Channels.",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    fun discard(card: SuggestionCardEntity) {
        viewModelScope.launch { repo.discard(card) }
    }

    fun restore(channelId: String) {
        viewModelScope.launch { repo.restore(channelId) }
    }
}

private val runTime = DateTimeFormatter.ofPattern("MMM d, yyyy, HH:mm", Locale.ENGLISH)

private fun SuggestionRunEntity.summary(): String = buildString {
    append(runTime.format(Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault())))
    append(" · ").append(model)
    if (automatic) append(" · automatic")
    if (error == null) {
        append(" · ${SuggestionsRepository.parse(resultJson).size} suggestions")
        append(" · $inputTokens token in, $outputTokens out")
        costUsd?.let { append(" · ≈ $").append(String.format(Locale.US, "%.3f", it)) }
    } else {
        append(" · error")
    }
}

/** Fasi 10 e 11: i suggerimenti di Claude, verificati su YouTube, come schede da aprire o scartare. */
@Composable
fun SuggestionsScreen(vm: SuggestionsViewModel = viewModel()) {
    val context = LocalContext.current
    val runs by vm.repo.runs.collectAsState(initial = emptyList())
    val model by vm.model.collectAsState(initial = SettingsStore.DEFAULT_SUGGESTIONS_MODEL)
    val discarded by vm.repo.discarded.collectAsState(initial = emptyList())
    val selected = runs.firstOrNull { it.id == vm.selectedId } ?: runs.firstOrNull()
    val cardsFlow = remember(selected?.id) { selected?.let { vm.repo.cards(it.id) } }
    val cards by (cardsFlow ?: kotlinx.coroutines.flow.flowOf(emptyList())).collectAsState(initial = emptyList())
    val busy = vm.progress != null
    var confirm by remember { mutableStateOf(false) }
    var showDiscarded by remember { mutableStateOf(false) }
    val lastCost = runs.firstOrNull { it.costUsd != null }?.costUsd

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
                Text("Discover", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { confirm = true }, enabled = !busy) { Text("Generate suggestions") }
                Text(
                    "Model: $model (change it in Settings).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                vm.progress?.let {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                }
                if (selected != null) {
                    Spacer(Modifier.height(16.dp))
                    Text(selected.summary(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    selected.verifyNote?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    selected.error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
                    }
                    if (selected.error == null && selected.verifyNote == null && !busy) {
                        OutlinedButton(onClick = { vm.verify(selected.id) }, modifier = Modifier.padding(top = 8.dp)) {
                            Text("Verify on YouTube")
                        }
                    }
                    if (selected.verifyNote != null && cards.isEmpty() && !busy) {
                        Text(
                            "No cards to show: this run's channels were dismissed, followed or not found.",
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                } else if (!busy) {
                    Spacer(Modifier.height(24.dp))
                    Text("No suggestions yet. Tap \"Generate suggestions\".")
                }
            }
        }
        items(cards, key = { it.id }) { card ->
            SuggestionCard(
                card,
                onOpen = { openChannelInYouTube(context, card.channelId) },
                onDiscard = { vm.discard(card) },
                onSubscribe = { vm.subscribe(card) },
                subscribing = card.channelId in vm.subscribing,
            )
        }
        if (runs.size > 1) {
            item {
                Text(
                    "Previous runs",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 4.dp),
                )
            }
            items(runs, key = { "run-${it.id}" }) { run ->
                Text(
                    run.summary(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (run.id == selected?.id) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.fillMaxWidth().clickable { vm.selectedId = run.id }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                )
                HorizontalDivider(Modifier.padding(horizontal = 20.dp))
            }
        }
        if (discarded.isNotEmpty()) {
            item {
                TextButton(
                    onClick = { showDiscarded = !showDiscarded },
                    modifier = Modifier.padding(start = 8.dp, top = 16.dp),
                ) { Text(if (showDiscarded) "Hide dismissed channels" else "Dismissed channels (${discarded.size})") }
            }
            if (showDiscarded) {
                items(discarded, key = { "discarded-${it.channelId}" }) { d ->
                    Row(
                        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(d.title, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.restore(d.channelId) }) { Text("Restore") }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Generate new suggestions?") },
            text = {
                Text(
                    "This costs money: the request goes to Claude ($model) and is paid with your Anthropic key's credit" +
                        (lastCost?.let { ", about " + String.format(Locale.US, "$%.2f", it) + " like last time" } ?: "") +
                        ". Verifying the channels also uses up to ${SuggestionsRepository.VERIFY_QUOTA_CAP} YouTube quota units."
                )
            },
            confirmButton = { TextButton(onClick = { confirm = false; vm.generate() }) { Text("Yes, generate") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SuggestionCard(
    card: SuggestionCardEntity,
    onOpen: () -> Unit,
    onDiscard: () -> Unit,
    onSubscribe: () -> Unit,
    subscribing: Boolean,
) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = card.avatarUrl,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp).clip(CircleShape),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(card.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        card.subscribers?.let { formatSubscribers(it) } ?: "Subscribers hidden",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AssistChip(onClick = {}, label = { Text(kindLabel(card.kind)) })
            }
            Spacer(Modifier.height(8.dp))
            Text(card.reason, style = MaterialTheme.typography.bodyMedium)
            if (card.recentTitles.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text("Latest", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                card.recentTitles.lines().forEach {
                    Text("• $it", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDiscard, enabled = !subscribing) { Text("Dismiss") }
                TextButton(onClick = onOpen) { Text("YouTube") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onSubscribe, enabled = !subscribing) {
                    Text(if (subscribing) "Subscribing…" else "Subscribe")
                }
            }
        }
    }
}

/** Kind of suggestion, in English also for runs made before the app switched language. */
private fun kindLabel(kind: String) = when (kind) {
    "simile", "similar" -> "Similar"
    "fuori dalla bolla", "outside the bubble" -> "Outside your bubble"
    else -> kind
}

/** "1.2M subscribers", "45,300 subscribers". */
fun formatSubscribers(n: Long): String = when {
    n >= 1_000_000 -> String.format(Locale.ENGLISH, "%.1fM subscribers", n / 1_000_000.0)
    n >= 1_000 -> String.format(Locale.ENGLISH, "%,d subscribers", n)
    else -> "$n subscribers"
}

/** Apre la pagina del canale nell'app YouTube, o nel browser, per dare un'occhiata prima di iscriversi. */
fun openChannelInYouTube(context: android.content.Context, channelId: String) {
    val uri = android.net.Uri.parse("https://www.youtube.com/channel/$channelId")
    val app = android.content.Intent(android.content.Intent.ACTION_VIEW, uri).setPackage("com.google.android.youtube")
    try {
        context.startActivity(app)
    } catch (e: android.content.ActivityNotFoundException) {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri))
    }
}
