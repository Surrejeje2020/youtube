package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import io.github.surrejeje2020.iscrizioni.data.SecretStore
import io.github.surrejeje2020.iscrizioni.data.SettingsStore
import io.github.surrejeje2020.iscrizioni.data.YouTubeApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Il canale YouTube di cui leggere le iscrizioni. */
@Composable
fun MyChannelSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember { SettingsStore(context) }
    val secrets = remember { SecretStore(context) }
    val channel by settings.myChannel.collectAsState(initial = null)
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun save() {
        busy = true
        errorMsg = null
        scope.launch {
            try {
                val key = secrets.flow(ApiKey.YouTube).first()
                    ?: error("Prima salva la chiave YouTube Data API qui sotto.")
                settings.setMyChannel(YouTubeApi.findChannel(key, input))
                input = ""
            } catch (e: java.io.IOException) {
                errorMsg = "Nessuna connessione: controlla la rete e riprova."
            } catch (e: Exception) {
                errorMsg = e.message ?: e.javaClass.simpleName
            }
            busy = false
        }
    }

    val current = channel
    if (current != null) {
        Text("Canale: ${current.title.ifEmpty { current.id }}", style = MaterialTheme.typography.bodyLarge)
        Text(current.id, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = { scope.launch { settings.setMyChannel(null) } }) { Text("Cambia canale") }
    } else {
        Text(
            "Il canale di cui leggere le iscrizioni: scrivi il suo @handle o incolla il link.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = input,
            onValueChange = { input = it; errorMsg = null },
            label = { Text("@handle o link del canale") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = ::save, enabled = input.isNotBlank() && !busy) { Text(if (busy) "Cerco…" else "Salva") }
        }
    }
    errorMsg?.let {
        Spacer(Modifier.height(8.dp))
        Text("✗ $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
}
