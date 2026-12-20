package io.github.surrejeje2020.iscrizioni.ui

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.collectAsState
import io.github.surrejeje2020.iscrizioni.data.FeedRepository
import io.github.surrejeje2020.iscrizioni.data.SyncStatus
import io.github.surrejeje2020.iscrizioni.db.VideoEntity
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/** Collega le schermate al repository e avvia una sincronizzazione all'apertura dell'app. */
class FeedViewModel(app: Application) : AndroidViewModel(app) {
    val repo = FeedRepository.get(app)

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch { repo.sync() }
    }

    private val settings = io.github.surrejeje2020.iscrizioni.data.SettingsStore(app)

    fun open(context: Context, video: VideoEntity) {
        viewModelScope.launch {
            repo.setWatched(video.id, true)
            if (video.watchLaterAt != null) repo.setWatchLater(video.id, false)
            when (settings.player.first()) {
                io.github.surrejeje2020.iscrizioni.data.PlayerMode.InApp -> PlayerActivity.start(context, video.id)
                io.github.surrejeje2020.iscrizioni.data.PlayerMode.ChromeTab -> openInChromeTab(context, video.id)
                io.github.surrejeje2020.iscrizioni.data.PlayerMode.YouTubeApp -> openInYouTube(context, video.id)
            }
        }
    }

    fun toggleWatched(video: VideoEntity) {
        viewModelScope.launch { repo.setWatched(video.id, !video.watched) }
    }

    /** Crea un gruppo e ci mette subito il canale da cui lo si è creato. */
    fun createGroupWith(name: String, channelId: String) {
        viewModelScope.launch { repo.setInGroup(repo.createGroup(name), channelId, true) }
    }

    fun deleteGroup(id: Long) {
        viewModelScope.launch { repo.deleteGroup(id) }
    }

    fun setInGroup(groupId: Long, channelId: String, inGroup: Boolean) {
        viewModelScope.launch { repo.setInGroup(groupId, channelId, inGroup) }
    }

    /** Apre il video in YouTube Music (con Premium continua a schermo bloccato). */
    fun openInMusic(context: Context, video: VideoEntity) {
        viewModelScope.launch {
            repo.setWatched(video.id, true)
            if (video.watchLaterAt != null) repo.setWatchLater(video.id, false)
            openInYouTubeMusic(context, video.id)
        }
    }

    fun toggleWatchLater(video: VideoEntity) {
        viewModelScope.launch { repo.setWatchLater(video.id, video.watchLaterAt == null) }
    }

    fun markWatched(video: VideoEntity) {
        viewModelScope.launch { repo.setWatched(video.id, true) }
    }

    fun markAllWatched(videos: List<VideoEntity>) {
        viewModelScope.launch { repo.markAllWatched(videos.map { it.id }) }
    }

    /** Segna come visti solo i video di un canale (filtro attivo in Novità): non conta come "tutto visto". */
    fun markChannelWatched(videos: List<VideoEntity>) {
        viewModelScope.launch { repo.markWatched(videos.map { it.id }) }
    }

    fun setHideWatched(hide: Boolean) {
        viewModelScope.launch { repo.setHideWatched(hide) }
    }

    /** Dalla scheda Canali: rilegge anche l'elenco delle iscrizioni. */
    fun refreshSubscriptions() {
        viewModelScope.launch { repo.sync(forceSubscriptions = true) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: FeedViewModel = viewModel()) {
    val context = LocalContext.current
    val hideWatched by vm.repo.hideWatched.collectAsState(initial = false)
    val groups by vm.repo.groups.collectAsState(initial = emptyList())
    val members by vm.repo.groupMembers.collectAsState(initial = emptyList())
    var groupPick by rememberSaveable { mutableStateOf<Long?>(null) }
    // Se il gruppo scelto è stato eliminato, il filtro si toglie da solo.
    val group = groupPick?.takeIf { id -> groups.any { it.id == id } }
    val videosFlow = remember(hideWatched, group) {
        if (group == null) vm.repo.latestVideos(FeedRepository.FEED_SIZE, hideWatched)
        else vm.repo.latestInGroup(group, FeedRepository.FEED_SIZE, hideWatched)
    }
    val latest by videosFlow.collectAsState(initial = null)
    val allLater by vm.repo.watchLater.collectAsState(initial = emptyList())
    val later = remember(allLater, members, group) {
        if (group == null) allLater
        else members.filter { it.groupId == group }.map { it.channelId }.toSet().let { ids -> allLater.filter { it.channelId in ids } }
    }
    var showLater by rememberSaveable { mutableStateOf(false) }
    val videos = if (showLater) later else latest
    val status by vm.repo.status.collectAsState()
    val lastSync by vm.repo.lastSync.collectAsState(initial = null)
    val syncing = status is SyncStatus.Running

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Home", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { vm.setHideWatched(!hideWatched) }) {
                Icon(
                    if (hideWatched) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (hideWatched) "Mostra i visti" else "Nascondi i visti",
                )
            }
            IconButton(onClick = vm::refresh, enabled = !syncing) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Aggiorna")
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = !showLater, onClick = { showLater = false }, label = { Text("Ultimi video") })
            FilterChip(
                selected = showLater,
                onClick = { showLater = true },
                label = { Text(if (later.isEmpty()) "Guarda dopo" else "Guarda dopo · ${later.size}") },
            )
        }
        GroupChips(groups, group) { groupPick = it }
        SyncBanner(status, onRetry = vm::refresh)
        PullToRefreshBox(isRefreshing = syncing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            val list = videos
            when {
                list == null -> Unit
                list.isEmpty() && showLater -> CenteredBox {
                    Text(
                        if (group != null) "Nessun video di questo gruppo in Guarda dopo."
                        else "Guarda dopo è vuota. Tieni premuto un video e scegli \"Guarda dopo\".",
                        textAlign = TextAlign.Center,
                    )
                }
                list.isEmpty() && group != null -> CenteredBox {
                    Text(
                        "Nessun video da mostrare per questo gruppo. Aggiungi canali al gruppo da Canali, tenendo premuto un canale.",
                        textAlign = TextAlign.Center,
                    )
                }
                list.isEmpty() && syncing -> CenteredBox { CircularProgressIndicator() }
                list.isEmpty() -> CenteredBox {
                    Text(
                        if (hideWatched) "Hai visto tutto. Tocca l'occhio in alto per mostrare anche i video visti."
                        else "Nessun video salvato. Trascina verso il basso per aggiornare.",
                        textAlign = TextAlign.Center,
                    )
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(list, key = { it.id }, contentType = { "video" }) { video ->
                        VideoCardWithMenu(video, vm, onClick = { vm.open(context, video) })
                    }
                    item {
                        Text(
                            lastSync?.let {
                                "Aggiornato ${timeAgo(Instant.ofEpochMilli(it.at))} · ultimo aggiornamento: ${it.units} unità di quota"
                            } ?: "",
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

/** Riga sotto il titolo: avanzamento della sincronizzazione o errore. */
@Composable
fun SyncBanner(status: SyncStatus, onRetry: () -> Unit) {
    when (status) {
        is SyncStatus.Running -> Text(
            status.progress,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        is SyncStatus.Failed -> Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                status.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRetry) { Text("Riprova") }
        }
        SyncStatus.Idle -> Unit
    }
}

/** Scheda video con il menu della pressione lunga: visto / non visto e Guarda dopo. */
@Composable
fun VideoCardWithMenu(video: VideoEntity, vm: FeedViewModel, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Box {
        VideoCard(
            video,
            onClick = onClick,
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                menu = true
            },
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(if (video.watched) "Segna come non visto" else "Segna come visto") },
                onClick = { menu = false; vm.toggleWatched(video) },
            )
            DropdownMenuItem(
                text = { Text(if (video.watchLaterAt == null) "Guarda dopo" else "Togli da Guarda dopo") },
                onClick = { menu = false; vm.toggleWatchLater(video) },
            )
            DropdownMenuItem(
                text = { Text("Ascolta in YouTube Music") },
                onClick = { menu = false; vm.openInMusic(context, video) },
            )
        }
    }
}

@Composable
fun VideoCard(video: VideoEntity, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .alpha(if (video.watched) 0.5f else 1f)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box {
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            val labels = listOfNotNull("VISTO".takeIf { video.watched }, "GUARDA DOPO".takeIf { video.watchLaterAt != null })
            if (labels.isNotEmpty()) {
                Row(Modifier.align(Alignment.TopStart).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    labels.forEach { label ->
                        Text(
                            label,
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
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
            "${video.channelTitle} · ${timeAgo(Instant.ofEpochMilli(video.publishedAt))}",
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

/**
 * Apre il video nell'app YouTube Music: con YouTube Premium lì continua anche a schermo bloccato.
 * Se YouTube Music non c'è, si apre il link nel browser.
 */
fun openInYouTubeMusic(context: Context, videoId: String) {
    val uri = android.net.Uri.parse("https://music.youtube.com/watch?v=$videoId")
    val app = android.content.Intent(android.content.Intent.ACTION_VIEW, uri).setPackage("com.google.android.apps.youtube.music")
    try {
        context.startActivity(app)
    } catch (e: android.content.ActivityNotFoundException) {
        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri))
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

/**
 * Esperimento Fase 8: il player ufficiale incorporato (pagina /embed di YouTube) in una scheda di Chrome
 * sopra l'app. Chrome ha già l'accesso a YouTube dell'utente, quindi niente verifica "non sei un bot".
 */
fun openInChromeTab(context: Context, videoId: String) {
    val url = Uri.parse("https://www.youtube.com/embed/$videoId?autoplay=1&rel=0")
    androidx.browser.customtabs.CustomTabsIntent.Builder()
        .setShowTitle(false)
        .setUrlBarHidingEnabled(true)
        .setShareState(androidx.browser.customtabs.CustomTabsIntent.SHARE_STATE_OFF)
        .setSendToExternalDefaultHandlerEnabled(false)
        .build()
        .launchUrl(context, url)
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
