package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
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
import io.github.surrejeje2020.iscrizioni.data.GoogleAuth
import io.github.surrejeje2020.iscrizioni.data.SettingsStore
import kotlinx.coroutines.launch

/** Accesso Google, che serve solo per iscriversi e disiscriversi dall'app. */
@Composable
fun GoogleAccountSection() {
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }
    val scope = rememberCoroutineScope()
    val savedClientId by store.oauthClientId.collectAsState(initial = null)
    val connected by store.googleChannel.collectAsState(initial = null)
    val myChannel by store.myChannel.collectAsState(initial = null)
    var clientId by remember { mutableStateOf("") }
    LaunchedEffect(savedClientId) { clientId = savedClientId.orEmpty() }
    var message by remember { mutableStateOf<String?>(null) }

    Column {
        Text(
            "Serve solo per iscriverti e disiscriverti dall'app. Nella pagina di Google scegli il canale " +
                "con le tue iscrizioni${myChannel?.let { " (${it.title})" } ?: ""}.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = clientId,
            onValueChange = { clientId = it },
            label = { Text("ID client OAuth (…apps.googleusercontent.com)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row {
            OutlinedButton(
                onClick = { scope.launch { store.setOauthClientId(clientId); message = "ID client salvato." } },
                enabled = clientId.trim() != savedClientId.orEmpty(),
            ) { Text("Salva ID") }
        }
        Spacer(Modifier.height(8.dp))
        val c = connected
        if (c == null) {
            Button(
                onClick = {
                    scope.launch {
                        message = runCatching { GoogleAuth.start(context) }.exceptionOrNull()?.message
                    }
                },
                enabled = !savedClientId.isNullOrBlank(),
            ) { Text("Accedi con Google") }
        } else {
            Text("Collegato al canale: ${c.title}", style = MaterialTheme.typography.bodyLarge)
            val me = myChannel
            if (me != null && me.id != c.id) {
                Text(
                    "Attenzione: non è il canale delle tue iscrizioni (${me.title}). Disconnetti e, nella pagina di Google, " +
                        "scegli quel canale.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else if (me != null) {
                Text("✓ È il canale delle tue iscrizioni.", style = MaterialTheme.typography.bodyMedium)
            }
            Row {
                TextButton(onClick = {
                    scope.launch {
                        message = runCatching { "Ricontrollato: ${GoogleAuth.myChannel(context).title}" }
                            .getOrElse { it.message }
                    }
                }) { Text("Ricontrolla") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { scope.launch { GoogleAuth.disconnect(context); message = "Disconnesso." } }) {
                    Text("Disconnetti")
                }
            }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier) }
    }
}
