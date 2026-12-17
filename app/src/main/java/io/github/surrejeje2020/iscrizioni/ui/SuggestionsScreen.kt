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
import androidx.compose.foundation.text.selection.SelectionContainer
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
}

private val runTime = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale.ITALIAN)

private fun SuggestionRunEntity.summary(): String = buildString {
    append(runTime.format(Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault())))
    append(" · ").append(model)
    if (error == null) {
        append(" · ${SuggestionsRepository.parse(resultJson).size} canali")
        append(" · $inputTokens token in, $outputTokens out")
        costUsd?.let { append(" · ≈ $").append(String.format(Locale.US, "%.3f", it)) }
    } else {
        append(" · errore")
    }
}

/** Fase 10: i suggerimenti di Claude, per ora come semplice elenco di testo da giudicare. */
@Composable
fun SuggestionsScreen(vm: SuggestionsViewModel = viewModel()) {
    val runs by vm.repo.runs.collectAsState(initial = emptyList())
    val model by vm.model.collectAsState(initial = SettingsStore.DEFAULT_SUGGESTIONS_MODEL)
    val selected = runs.firstOrNull { it.id == vm.selectedId } ?: runs.firstOrNull()
    val suggestions = remember(selected?.id) { SuggestionsRepository.parse(selected?.resultJson) }
    val busy = vm.progress != null

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
                Text("Suggerimenti", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(12.dp))
                Button(onClick = vm::generate, enabled = !busy) { Text("Genera suggerimenti") }
                Text(
                    "Modello: $model (si cambia in Impostazioni). I canali proposti non sono ancora verificati: " +
                        "qualcuno può essere sbagliato o inventato.",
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
                    selected.error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
                    }
                } else if (!busy) {
                    Spacer(Modifier.height(24.dp))
                    Text("Ancora nessun suggerimento. Tocca \"Genera suggerimenti\".")
                }
            }
        }
        items(suggestions) { s ->
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                SelectionContainer {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            AssistChip(onClick = {}, label = { Text(s.kind) })
                        }
                        Text(s.reason, style = MaterialTheme.typography.bodyMedium)
                        val where = listOf(s.handle, s.url).filter { it.isNotBlank() }.joinToString(" · ")
                        if (where.isNotEmpty()) {
                            Text(where, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(
                            "Ricerca: ${s.searchQuery}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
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
            items(runs, key = { it.id }) { run ->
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
        item { Spacer(Modifier.height(24.dp)) }
    }
}
