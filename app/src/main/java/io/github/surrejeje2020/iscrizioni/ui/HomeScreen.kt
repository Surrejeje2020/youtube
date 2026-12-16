package io.github.surrejeje2020.iscrizioni.ui

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import io.github.surrejeje2020.iscrizioni.data.ApiKey
import io.github.surrejeje2020.iscrizioni.data.QuotaTracker
import io.github.surrejeje2020.iscrizioni.data.SecretStore
import io.github.surrejeje2020.iscrizioni.data.SettingsStore
import io.github.surrejeje2020.iscrizioni.data.YouTubeApi
import io.github.surrejeje2020.iscrizioni.data.YouTubeException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Duration
import java.time.Instant

sealed interface FeedState {
    data class Loading(val progress: String) : FeedState
    data object NotConfigured : FeedState
    data class Error(val message: String) : FeedState
    data class Loaded(val videos: List<YouTubeApi.Video>, val channels: Int, val quotaUnits: Int) : FeedState
}

/** Prototipo: niente database, si ricarica a ogni apertura dell'app. */
class FeedViewModel(app: Application) : AndroidViewModel(app) {
    var state by mutableStateOf<FeedState>(FeedState.Loading("Carico…"))
        private set
    private var loadedOnce = false

    fun loadIfNeeded() {
        if (!loadedOnce) refresh()
    }

    fun refresh() {
        loadedOnce = true
        state = FeedState.Loading("Carico le iscrizioni…")
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val channel = SettingsStore(ctx).myChannel.first()
            val key = SecretStore(ctx).flow(ApiKey.YouTube).first()
            if (channel == null || key == null) {
                state = FeedState.NotConfigured
                loadedOnce = false
                return@launch
            }
            state = try {
                val before = QuotaTracker.sessionUnits
                val (videos, channels) = loadFeed(key, channel.id)
                FeedState.Loaded(videos, channels, QuotaTracker.sessionUnits - before)
            } catch (e: YouTubeException) {
                FeedState.Error(e.message ?: "Errore YouTube.")
            } catch (e: java.io.IOException) {
                FeedState.Error("Nessuna connessione: controlla la rete e riprova.")
            } catch (e: Exception) {
                FeedState.Error(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private suspend fun loadFeed(key: String, myChannelId: String): Pair<List<YouTubeApi.Video>, Int> = coroutineScope {
        val subs = YouTubeApi.subscriptions(key, myChannelId)
        // Ultimi video lunghi di ogni canale, 8 richieste alla volta.
        val gate = Semaphore(8)
        var done = 0
        val refs = subs.map { sub ->
            async {
                gate.withPermit {
                    YouTubeApi.latestLongUploads(key, sub.channelId).also {
                        done++
                        state = FeedState.Loading("Leggo i canali: $done di ${subs.size}")
                    }
                }
            }
        }.awaitAll().flatten()
        val newest = refs.sortedByDescending { it.publishedAt }.distinctBy { it.id }.take(FEED_SIZE)
        YouTubeApi.videos(key, newest.map { it.id }).sortedByDescending { it.publishedAt } to subs.size
    }

    companion object {
        const val FEED_SIZE = 50
    }
}

@Composable
fun HomeScreen(vm: FeedViewModel = viewModel()) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.loadIfNeeded() }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Home", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = vm::refresh, enabled = vm.state !is FeedState.Loading) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Ricarica")
            }
        }
        when (val s = vm.state) {
            is FeedState.Loading -> CenteredBox {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text(s.progress)
            }
            FeedState.NotConfigured -> CenteredBox {
                Text("In Impostazioni salva la chiave YouTube e il tuo canale per vedere i video.", textAlign = TextAlign.Center)
            }
            is FeedState.Error -> CenteredBox {
                Text(s.message, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(16.dp))
                Button(onClick = vm::refresh) { Text("Riprova") }
            }
            is FeedState.Loaded -> if (s.videos.isEmpty()) {
                CenteredBox { Text("Nessun video trovato.", textAlign = TextAlign.Center) }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(s.videos, key = { it.id }) { video ->
                        VideoCard(video) { openInYouTube(context, video.id) }
                    }
                    item {
                        Text(
                            "${s.videos.size} video da ${s.channels} canali · questo caricamento: ${s.quotaUnits} unità di quota",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoCard(video: YouTubeApi.Video, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Box {
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            if (video.durationSeconds > 0) {
                Text(
                    formatDuration(video.durationSeconds),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(video.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            "${video.channelTitle} · ${timeAgo(video.publishedAt)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CenteredBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

/** Apre il video nell'app YouTube ufficiale; se non c'è, nel browser. */
fun openInYouTube(context: Context, videoId: String) {
    val app = Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:$videoId")).setPackage("com.google.android.youtube")
    try {
        context.startActivity(app)
    } catch (e: ActivityNotFoundException) {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$videoId")))
    }
}

fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun timeAgo(at: Instant, now: Instant = Instant.now()): String {
    val d = Duration.between(at, now)
    val minutes = d.toMinutes()
    return when {
        minutes < 1 -> "adesso"
        minutes < 60 -> if (minutes == 1L) "1 minuto fa" else "$minutes minuti fa"
        d.toHours() < 24 -> if (d.toHours() == 1L) "1 ora fa" else "${d.toHours()} ore fa"
        d.toDays() < 30 -> if (d.toDays() == 1L) "ieri" else "${d.toDays()} giorni fa"
        d.toDays() < 365 -> (d.toDays() / 30).let { if (it == 1L) "1 mese fa" else "$it mesi fa" }
        else -> (d.toDays() / 365).let { if (it == 1L) "1 anno fa" else "$it anni fa" }
    }
}
