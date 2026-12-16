package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.surrejeje2020.iscrizioni.data.ApiKey
import io.github.surrejeje2020.iscrizioni.data.SecretStore
import kotlinx.coroutines.launch

@Composable
fun ApiKeysSection() {
    val context = LocalContext.current
    val store = remember { SecretStore(context) }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        ApiKeyField(store, ApiKey.YouTube, "Chiave YouTube Data API")
        ApiKeyField(store, ApiKey.Anthropic, "Chiave Anthropic (Claude)")
    }
}

@Composable
private fun ApiKeyField(store: SecretStore, key: ApiKey, label: String) {
    val scope = rememberCoroutineScope()
    // "Loading" finché DataStore non ha letto il valore salvato.
    val saved by store.flow(key).collectAsState(initial = LOADING)
    var text by remember { mutableStateOf("") }
    var edited by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(saved) {
        if (!edited && saved != LOADING) text = saved ?: ""
    }

    val loaded = saved != LOADING
    val savedValue = if (loaded) saved ?: "" else ""
    val dirty = loaded && text.trim() != savedValue
    val status = when {
        !loaded -> "Caricamento…"
        dirty -> "Modifiche non salvate"
        savedValue.isEmpty() -> "Non impostata"
        else -> "Salvata (cifrata sul telefono)"
    }

    OutlinedTextField(
        value = text,
        onValueChange = { text = it; edited = true },
        label = { Text(label) },
        singleLine = true,
        enabled = loaded,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (visible) "Nascondi" else "Mostra",
                )
            }
        },
        supportingText = { Text(status) },
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { scope.launch { store.save(key, text); edited = false } },
            enabled = dirty,
        ) { Text("Salva") }
        if (savedValue.isNotEmpty()) {
            TextButton(onClick = { scope.launch { store.save(key, ""); text = ""; edited = false } }) {
                Text("Cancella")
            }
        }
    }
}

private const val LOADING = "\u0000loading"
