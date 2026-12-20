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
        progress = "Preparo…"
        viewModelScope.launch {
            selectedId = repo.generate { progress = it }
            progress = null
        }
    }

    /** Per le generazioni fatte prima della verifica (build 25). */
    fun verify(runId: Long) {
        if (progress != null) return
        progress = "Preparo…"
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
                error ?: "Iscritto a ${card.title}: lo trovi in Canali.",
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

private val runTime = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale.ITALIAN)

private fun SuggestionRunEntity.summary(): String = buildString {
    append(runTime.format(Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault())))
    append(" · ").append(model)
    if (automatic) append(" · automatica")
    if (error == null) {
        append(" · ${SuggestionsRepository.parse(resultJson).size} proposte")
        append(" · $inputTokens token in, $outputTokens out")
        costUsd?.let { append(" · ≈ $").append(String.format(Locale.US, "%.3f", it)) }
    } else {
        append(" · errore")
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
                Text("Suggerimenti", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { confirm = true }, enabled = !busy) { Text("Genera suggerimenti") }
                Text(
                    "Modello: $model (si cambia in Impostazioni).",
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
                            Text("Verifica su YouTube")
                        }
                    }
                    if (selected.verifyNote != null && cards.isEmpty() && !busy) {
                        Text(
                            "Nessuna scheda da mostrare: i canali di questa generazione sono stati scartati, seguiti o non trovati.",
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                } else if (!busy) {
                    Spacer(Modifier.height(24.dp))
                    Text("Ancora nessun suggerimento. Tocca \"Genera suggerimenti\".")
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
                    "Generazioni precedenti",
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
                ) { Text(if (showDiscarded) "Nascondi i canali scartati" else "Canali scartati (${discarded.size})") }
            }
            if (showDiscarded) {
                items(discarded, key = { "discarded-${it.channelId}" }) { d ->
                    Row(
                        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(d.title, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.restore(d.channelId) }) { Text("Ripristina") }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Generare nuovi suggerimenti?") },
            text = {
                Text(
                    "Costa soldi: la richiesta va a Claude ($model) e si paga con il credito della tua chiave Anthropic" +
                        (lastCost?.let { ", circa " + String.format(Locale.US, "$%.2f", it) + " come l'ultima volta" } ?: "") +
                        ". La verifica dei canali usa anche fino a ${SuggestionsRepository.VERIFY_QUOTA_CAP} unità di quota YouTube."
                )
            },
            confirmButton = { TextButton(onClick = { confirm = false; vm.generate() }) { Text("Sì, genera") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Annulla") } },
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
                        card.subscribers?.let { formatSubscribers(it) } ?: "Iscritti nascosti",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AssistChip(onClick = {}, label = { Text(card.kind) })
            }
            Spacer(Modifier.height(8.dp))
            Text(card.reason, style = MaterialTheme.typography.bodyMedium)
            if (card.recentTitles.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text("Ultimi video", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                card.recentTitles.lines().forEach {
                    Text("• $it", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDiscard, enabled = !subscribing) { Text("Scarta") }
                TextButton(onClick = onOpen) { Text("YouTube") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onSubscribe, enabled = !subscribing) {
                    Text(if (subscribing) "Iscrizione…" else "Iscriviti")
                }
            }
        }
    }
}

/** "1,2 mln di iscritti", "45.300 iscritti". */
fun formatSubscribers(n: Long): String = when {
    n >= 1_000_000 -> String.format(Locale.ITALIAN, "%.1f mln di iscritti", n / 1_000_000.0)
    n >= 1_000 -> String.format(Locale.ITALIAN, "%,d iscritti", n)
    else -> "$n iscritti"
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
