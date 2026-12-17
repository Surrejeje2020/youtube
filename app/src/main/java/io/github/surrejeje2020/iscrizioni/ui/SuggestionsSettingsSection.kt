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
import io.github.surrejeje2020.iscrizioni.data.SettingsStore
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
    }
}
