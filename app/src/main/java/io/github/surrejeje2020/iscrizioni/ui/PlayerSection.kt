package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import io.github.surrejeje2020.iscrizioni.data.PlayerMode
import io.github.surrejeje2020.iscrizioni.data.SettingsStore
import kotlinx.coroutines.launch

/** Fase 8: dove si aprono i video. */
@Composable
fun PlayerSection() {
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }
    val scope = rememberCoroutineScope()
    val current by store.player.collectAsState(initial = PlayerMode.YouTubeApp)

    Column(Modifier.selectableGroup()) {
        Text("Player", style = MaterialTheme.typography.bodyLarge)
        PlayerMode.entries.forEach { value ->
            val label = value.label
            Row(
                Modifier.fillMaxWidth().selectable(
                    selected = current == value,
                    onClick = { scope.launch { store.setPlayer(value) } },
                    role = Role.RadioButton,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = current == value, onClick = null)
                Text(label, modifier = Modifier.padding8())
            }
        }
        Text(
            "Le due prove usano il player ufficiale incorporato di YouTube: \"Dentro l'app\" in una finestra " +
                "dell'app, \"Scheda di Chrome\" in una scheda di Chrome sopra l'app, dove hai già fatto l'accesso.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun Modifier.padding8() = padding(start = 8.dp, top = 12.dp, bottom = 12.dp)
