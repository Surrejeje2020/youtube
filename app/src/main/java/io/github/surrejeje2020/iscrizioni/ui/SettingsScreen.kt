package io.github.surrejeje2020.iscrizioni.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.surrejeje2020.iscrizioni.BuildConfig
import io.github.surrejeje2020.iscrizioni.update.Updater
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen() {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        Text("Impostazioni", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(24.dp))
        SectionTitle("Il tuo canale")
        MyChannelSection()
        Spacer(Modifier.height(32.dp))
        SectionTitle("Accesso Google")
        GoogleAccountSection()
        Spacer(Modifier.height(32.dp))
        SectionTitle("Chiavi API")
        ApiKeysSection()
        Spacer(Modifier.height(32.dp))
        SectionTitle("Suggerimenti")
        SuggestionsSettingsSection()
        Spacer(Modifier.height(32.dp))
        SectionTitle("Aggiornamento automatico")
        BackgroundSyncSection()
        Spacer(Modifier.height(32.dp))
        SectionTitle("Riproduzione")
        PlayerSection()
        Spacer(Modifier.height(32.dp))
        SectionTitle("Diagnostica")
        DiagnosticsSection()
        Spacer(Modifier.height(32.dp))
        SectionTitle("App")
        UpdateSection()
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.height(4.dp))
    HorizontalDivider()
    Spacer(Modifier.height(12.dp))
}

/** Versione installata e tasto Aggiorna (da GitHub Releases). */
@Composable
private fun UpdateSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }

    fun checkForUpdate() {
        // Il permesso "installa app sconosciute" si concede una sola volta.
        if (!context.packageManager.canRequestPackageInstalls()) {
            status = "Consenti a Iscrizioni di installare app, poi torna qui e premi di nuovo Aggiorna."
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            )
            return
        }
        busy = true
        status = "Controllo aggiornamenti…"
        progress = null
        scope.launch {
            try {
                val release = Updater.latestRelease()
                if (release.versionCode <= BuildConfig.VERSION_CODE) {
                    status = "Sei aggiornato."
                } else {
                    status = "Scarico la build ${release.versionCode}…"
                    progress = 0f
                    val apk = Updater.download(context, release) { p -> progress = p }
                    progress = null
                    status = "Conferma l'installazione."
                    Updater.install(context, apk)
                }
            } catch (e: Exception) {
                progress = null
                status = "Errore: ${e.message ?: e.javaClass.simpleName}"
                io.github.surrejeje2020.iscrizioni.data.ErrorLog.add("Aggiorna app", "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
            } finally {
                busy = false
            }
        }
    }

    Text("Versione ${BuildConfig.VERSION_NAME} · build ${BuildConfig.VERSION_CODE}", style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(12.dp))
    Button(onClick = ::checkForUpdate, enabled = !busy) { Text("Aggiorna") }
    progress?.let {
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
    }
    status?.let {
        Spacer(Modifier.height(12.dp))
        Text(it)
    }
}
