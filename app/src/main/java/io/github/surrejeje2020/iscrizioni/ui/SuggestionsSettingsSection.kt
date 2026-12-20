package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.surrejeje2020.iscrizioni.data.AutoSuggestions
import io.github.surrejeje2020.iscrizioni.data.SettingsStore
import io.github.surrejeje2020.iscrizioni.data.SuggestionsRepository
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch

/** Fase 10: il modello Claude che genera i suggerimenti. */
@Composable
fun SuggestionsSettingsSection() {
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }
    val scope = rememberCoroutineScope()
    val saved by store.suggestionsModel.collectAsState(initial = SettingsStore.DEFAULT_SUGGESTIONS_MODEL)
    var text by remember { mutableStateOf(saved) }
    LaunchedEffect(saved) { text = saved }

    Column {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("Modello Claude") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row {
            OutlinedButton(onClick = { scope.launch { store.setSuggestionsModel(text) } }, enabled = text.trim() != saved) {
                Text("Salva")
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { scope.launch { store.setSuggestionsModel(SettingsStore.DEFAULT_SUGGESTIONS_MODEL) } }) {
                Text("Predefinito")
            }
        }
        Text(
            "Predefinito: ${SettingsStore.DEFAULT_SUGGESTIONS_MODEL}. Altri esempi: claude-sonnet-5-5 (costa circa la metà), " +
                "claude-fable-5-2 (il più capace, costa il doppio).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AutoSuggestionsSettings()
    }
}

/** Fase 12: generazione automatica una volta al mese, e una prova immediata. */
@Composable
private fun AutoSuggestionsSettings() {
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }
    val repo = remember { SuggestionsRepository.get(context) }
    val scope = rememberCoroutineScope()
    val auto by store.autoSuggestions.collectAsState(initial = true)
    val runs by repo.runs.collectAsState(initial = emptyList())
    var confirmTest by remember { mutableStateOf(false) }
    var testStarted by remember { mutableStateOf(false) }
    val lastOk = runs.firstOrNull { it.error == null }?.createdAt

    Spacer(Modifier.height(16.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Genera da solo una volta al mese", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = auto, onCheckedChange = { on ->
            scope.launch {
                store.setAutoSuggestions(on)
                AutoSuggestions.schedule(context, on)
            }
        })
    }
    Text(
        if (!auto) "Spento: i suggerimenti si generano solo col pulsante."
        else {
            val days = lastOk?.let {
                AutoSuggestions.INTERVAL_DAYS - TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - it)
            }
            "Solo con Wi-Fi; quando sono pronti arriva una notifica. " + when {
                days == null || days <= 0 -> "La prossima generazione parte appena c'è il Wi-Fi."
                days == 1L -> "La prossima tra circa 1 giorno."
                else -> "La prossima tra circa $days giorni."
            }
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedButton(onClick = { confirmTest = true }, modifier = Modifier.padding(top = 8.dp)) {
        Text("Prova adesso la generazione automatica")
    }
    if (testStarted) {
        Text(
            "Avviata in background: tra un minuto circa dovrebbe arrivare la notifica.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (confirmTest) {
        AlertDialog(
            onDismissRequest = { confirmTest = false },
            title = { Text("Provare la generazione automatica?") },
            text = {
                Text(
                    "Fa subito una generazione come se fosse passato un mese: costa come una generazione normale " +
                        "(credito Anthropic e quota YouTube). Poi controlla che arrivi la notifica."
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmTest = false; testStarted = true; AutoSuggestions.runNow(context) }) {
                    Text("Sì, prova")
                }
            },
            dismissButton = { TextButton(onClick = { confirmTest = false }) { Text("Annulla") } },
        )
    }
}
