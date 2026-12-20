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
            label = { Text("Claude model") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row {
            OutlinedButton(onClick = { scope.launch { store.setSuggestionsModel(text) } }, enabled = text.trim() != saved) {
                Text("Save")
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { scope.launch { store.setSuggestionsModel(SettingsStore.DEFAULT_SUGGESTIONS_MODEL) } }) {
                Text("Default")
            }
        }
        Text(
            "Default: ${SettingsStore.DEFAULT_SUGGESTIONS_MODEL}. Other examples: claude-sonnet-5-5 (about half the cost), " +
                "claude-fable-5-2 (the most capable, twice the cost).",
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
        Text("Generate by itself once a month", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = auto, onCheckedChange = { on ->
            scope.launch {
                store.setAutoSuggestions(on)
                AutoSuggestions.schedule(context, on)
            }
        })
    }
    Text(
        if (!auto) "Off: suggestions are generated only with the button."
        else {
            val days = lastOk?.let {
                AutoSuggestions.INTERVAL_DAYS - TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - it)
            }
            "Wi-Fi only; you get a notification when they're ready. " + when {
                days == null || days <= 0 -> "The next run starts as soon as there's Wi-Fi."
                days == 1L -> "The next one in about 1 day."
                else -> "The next one in about $days days."
            }
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedButton(onClick = { confirmTest = true }, modifier = Modifier.padding(top = 8.dp)) {
        Text("Try the automatic run now")
    }
    if (testStarted) {
        Text(
            "Started in the background: the notification should arrive in about a minute.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (confirmTest) {
        AlertDialog(
            onDismissRequest = { confirmTest = false },
            title = { Text("Try the automatic run?") },
            text = {
                Text(
                    "Runs a generation now as if a month had passed: it costs like a normal run " +
                        "(Anthropic credit and YouTube quota). Then check the notification arrives."
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmTest = false; testStarted = true; AutoSuggestions.runNow(context) }) {
                    Text("Yes, try")
                }
            },
            dismissButton = { TextButton(onClick = { confirmTest = false }) { Text("Cancel") } },
        )
    }
}
