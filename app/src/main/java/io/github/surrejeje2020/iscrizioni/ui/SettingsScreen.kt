package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.runtime.collectAsState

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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Settings", eyebrow = "RossTube")
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp)) {
            SectionTitle("Your channel")
            MyChannelSection()
            Spacer(Modifier.height(32.dp))
            SectionTitle("Google sign-in")
            GoogleAccountSection()
            Spacer(Modifier.height(32.dp))
            SectionTitle("API keys")
            ApiKeysSection()
            Spacer(Modifier.height(32.dp))
            SectionTitle("Discover")
            SuggestionsSettingsSection()
            Spacer(Modifier.height(32.dp))
            SectionTitle("Automatic refresh")
            BackgroundSyncSection()
            Spacer(Modifier.height(32.dp))
            SectionTitle("Playback")
            PlayerSection()
            Spacer(Modifier.height(32.dp))
            SectionTitle("Hidden videos")
            HiddenVideosSection()
            Spacer(Modifier.height(32.dp))
            SectionTitle("Diagnostics")
            DiagnosticsSection()
            Spacer(Modifier.height(32.dp))
            SectionTitle("App")
            UpdateSection()
        }
    }
}

@Composable
fun SectionTitle(text: String) {
    Eyebrow(text, size = 12)
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
            status = "Allow Iscrizioni to install apps, then come back and tap Update again."
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            )
            return
        }
        busy = true
        status = "Checking for updates…"
        progress = null
        scope.launch {
            try {
                val release = Updater.latestRelease()
                if (release.versionCode <= BuildConfig.VERSION_CODE) {
                    status = "You're up to date."
                } else {
                    status = "Downloading build ${release.versionCode}…"
                    progress = 0f
                    val apk = Updater.download(context, release) { p -> progress = p }
                    progress = null
                    status = "Confirm the installation."
                    Updater.install(context, apk)
                }
            } catch (e: Exception) {
                progress = null
                status = "Error: ${e.message ?: e.javaClass.simpleName}"
                io.github.surrejeje2020.iscrizioni.data.ErrorLog.add("Update app", "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
            } finally {
                busy = false
            }
        }
    }

    Text("Version ${BuildConfig.VERSION_NAME} · build ${BuildConfig.VERSION_CODE}", style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(12.dp))
    Button(onClick = ::checkForUpdate, enabled = !busy) { Text("Refresh") }
    progress?.let {
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
    }
    status?.let {
        Spacer(Modifier.height(12.dp))
        Text(it)
    }
}

/** Video tolti con "Not interested" (build 41): si possono rimettere tutti nelle liste. */
@Composable
private fun HiddenVideosSection(vm: FeedViewModel = androidx.lifecycle.viewmodel.compose.viewModel()) {
    val count by vm.repo.hiddenCount.collectAsState(initial = 0)
    Text(
        when (count) {
            0 -> "No hidden videos. Long-press a video and choose \"Not interested\" to hide it everywhere."
            1 -> "1 video hidden with \"Not interested\"."
            else -> "$count videos hidden with \"Not interested\"."
        },
        style = MaterialTheme.typography.bodyMedium,
    )
    if (count > 0) {
        androidx.compose.material3.TextButton(onClick = vm::unhideAll) { Text("Restore all") }
    }
}
