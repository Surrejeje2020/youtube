package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import io.github.surrejeje2020.iscrizioni.data.BackgroundSync
import io.github.surrejeje2020.iscrizioni.data.SettingsStore
import kotlinx.coroutines.launch
import java.time.Instant

private val intervals = listOf(0 to "Off", 2 to "Every 2 hours", 4 to "Every 4 hours", 8 to "Every 8 hours", 12 to "Every 12 hours")

/** Fase 9: ogni quante ore l'app si aggiorna da sola, e com'è andato l'ultimo aggiornamento automatico. */
@Composable
fun BackgroundSyncSection() {
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }
    val scope = rememberCoroutineScope()
    val hours by store.syncIntervalHours.collectAsState(initial = SettingsStore.DEFAULT_SYNC_HOURS)
    val last by store.lastBackgroundRun.collectAsState(initial = null)

    Column(Modifier.selectableGroup()) {
        intervals.forEach { (value, label) ->
            Row(
                Modifier.fillMaxWidth().selectable(
                    selected = hours == value,
                    onClick = {
                        scope.launch {
                            store.setSyncIntervalHours(value)
                            BackgroundSync.schedule(context, value)
                        }
                    },
                    role = Role.RadioButton,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = hours == value, onClick = null)
                Text(label, modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 10.dp))
            }
        }
        Text(
            "Only with a network and battery not low, no notifications. Each refresh uses about 110 quota units.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            last?.let { run ->
                "Last automatic refresh: ${timeAgo(Instant.ofEpochMilli(run.at))}" +
                    (run.error?.let { " · error: $it" } ?: " · succeeded")
            } ?: "No automatic refresh yet.",
            style = MaterialTheme.typography.bodyMedium,
            color = if (last?.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
