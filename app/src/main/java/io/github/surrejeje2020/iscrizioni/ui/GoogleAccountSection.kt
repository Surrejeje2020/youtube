package io.github.surrejeje2020.iscrizioni.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import com.google.android.gms.auth.api.identity.AuthorizationResult
import io.github.surrejeje2020.iscrizioni.data.GoogleAccount
import io.github.surrejeje2020.iscrizioni.data.GoogleAuth
import io.github.surrejeje2020.iscrizioni.data.SettingsStore
import io.github.surrejeje2020.iscrizioni.data.YouTubeApi
import kotlinx.coroutines.launch

@Composable
fun GoogleAccountSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember { SettingsStore(context) }
    val account by settings.googleAccount.collectAsState(initial = null)
    var busy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    // Con il token in mano: legge il nome del canale (prova che YouTube risponde) e salva l'account.
    suspend fun finish(result: AuthorizationResult) {
        val token = result.accessToken ?: error("Google non ha restituito un token.")
        val title = YouTubeApi.myChannelTitle(token)
        settings.setGoogleAccount(GoogleAccount(GoogleAuth.email(result), title))
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        scope.launch {
            try {
                finish(GoogleAuth.resultFromIntent(context, res.data))
            } catch (e: Exception) {
                errorMsg = GoogleAuth.describe(e)
            } finally {
                busy = false
            }
        }
    }

    fun signIn() {
        busy = true
        errorMsg = null
        scope.launch {
            try {
                val result = GoogleAuth.authorize(context)
                if (result.hasResolution()) {
                    val pending = result.pendingIntent ?: error("Google non ha restituito la schermata di accesso.")
                    launcher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                    return@launch // busy torna false nel callback del launcher
                }
                finish(result)
            } catch (e: Exception) {
                errorMsg = GoogleAuth.describe(e)
            }
            busy = false
        }
    }

    fun signOut() {
        val email = account?.email
        busy = true
        errorMsg = null
        scope.launch {
            if (email != null) runCatching { GoogleAuth.revoke(context, email) }
            settings.setGoogleAccount(null)
            busy = false
        }
    }

    val current = account
    if (current == null) {
        Text("Serve per leggere le tue iscrizioni (solo lettura).", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        Button(onClick = ::signIn, enabled = !busy) { Text(if (busy) "Accesso in corso…" else "Accedi con Google") }
    } else {
        Text("Collegato come ${current.email ?: "account Google"}", style = MaterialTheme.typography.bodyLarge)
        Text(
            current.channelTitle?.let { "Canale YouTube: $it" } ?: "Nessun canale YouTube personale su questo account: le iscrizioni si controllano nella scheda Canali.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = ::signOut, enabled = !busy) { Text("Esci e revoca l'accesso") }
    }
    errorMsg?.let {
        Spacer(Modifier.height(8.dp))
        Text("✗ $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
    }
}
