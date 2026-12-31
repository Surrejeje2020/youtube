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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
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
        if (video.membersOnly) return openInYouTubeApp(context, video)
        viewModelScope.launch {
            repo.setOpened(video.id)
            when (settings.player.first()) {
                io.github.surrejeje2020.iscrizioni.data.PlayerMode.InApp -> PlayerActivity.start(
                    context, video.id, video.title, video.channelTitle, video.publishedAt,
                    resumeAt = if (video.finishedAt == null) video.positionSeconds else 0L,
                )
                io.github.surrejeje2020.iscrizioni.data.PlayerMode.ChromeTab -> openInChromeTab(context, video.id)
                io.github.surrejeje2020.iscrizioni.data.PlayerMode.YouTubeApp -> openInYouTube(context, video.id)
            }
        }
    }

    /** Dal menu: "Mark as watched" lo mette in Watched, "Mark as unwatched" lo fa tornare nuovo. */
    fun toggleWatched(video: VideoEntity) {
        viewModelScope.launch { if (video.finishedAt != null) repo.reset(video.id) else repo.setFinished(video.id) }
    }

    fun removeFromHistory(video: VideoEntity) {
        viewModelScope.launch { repo.removeFromHistory(video.id) }
    }

    /** Campanella di un canale; quando si accende avvisa se le notifiche non sono permesse. */
    fun setBell(context: Context, channelId: String, title: String, on: Boolean) {
        viewModelScope.launch { repo.setBell(channelId, on) }
        val msg = when {
            !on -> "Notifications off for $title."
            !io.github.surrejeje2020.iscrizioni.data.NewVideoNotifier.allowed(context) ->
                "Bell on for $title, but notifications are blocked: allow them in the phone's settings for RossTube."
            else -> "You'll be notified of new videos from $title."
        }
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_LONG).show()
    }

    /** "I'm a member": legge anche i video solo per membri di questo canale. */
    fun setMember(context: Context, channelId: String, title: String, on: Boolean) {
        val msg = if (on) "Looking for members-only videos from $title…" else "$title: members-only videos no longer fetched."
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
        viewModelScope.launch {
            val error = repo.setMember(channelId, on)
            if (error != null) android.widget.Toast.makeText(context, error, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    fun hide(video: VideoEntity) {
        viewModelScope.launch { repo.hide(video.id) }
    }

    fun unhideAll() {
        viewModelScope.launch { repo.unhideAll() }
    }

    fun clearHistory() {
        viewModelScope.launch { repo.clearHistory() }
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
            repo.setOpened(video.id)
            openInYouTubeMusic(context, video.id)
        }
    }

    fun openInYouTubeApp(context: Context, video: VideoEntity) {
        viewModelScope.launch {
            repo.setOpened(video.id)
            openInYouTube(context, video.id)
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
    val allHistory by vm.repo.history.collectAsState(initial = emptyList())
    val allFinished by vm.repo.finished.collectAsState(initial = emptyList())
    // Con un gruppo scelto, anche le liste personali mostrano solo i suoi canali.
    val groupChannels = remember(members, group) { group?.let { g -> members.filter { it.groupId == g }.map { it.channelId }.toSet() } }
    fun List<VideoEntity>.inGroup() = groupChannels?.let { ids -> filter { it.channelId in ids } } ?: this
    val later = remember(allLater, groupChannels) { allLater.inGroup() }
    val history = remember(allHistory, groupChannels) { allHistory.inGroup() }
    val finished = remember(allFinished, groupChannels) { allFinished.inGroup() }
    var modeName by rememberSaveable { mutableStateOf(HomeMode.Latest.name) }
    val mode = HomeMode.valueOf(modeName)
    val listState = androidx.compose.runtime.saveable.rememberSaveable(modeName, groupPick, saver = androidx.compose.foundation.lazy.LazyListState.Saver) { androidx.compose.foundation.lazy.LazyListState() }
    val showLater = mode == HomeMode.Later
    val videos = when (mode) {
        HomeMode.Latest -> latest
        HomeMode.Later -> later
        HomeMode.History -> history
        HomeMode.Watched -> finished
    }
    var confirmClear by remember { mutableStateOf(false) }
    val status by vm.repo.status.collectAsState()
    val lastSync by vm.repo.lastSync.collectAsState(initial = null)
    val syncing = status is SyncStatus.Running

    val unwatchedCount by vm.repo.unwatchedCount.collectAsState(initial = 0)
    val today = remember { java.time.LocalDate.now() }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            "Home",
            eyebrow = headerDate.format(today) + if (unwatchedCount > 0) " · $unwatchedCount new" else "",
        ) {
            RoundIconButton(
                if (hideWatched) TabIcons.EyeOff else TabIcons.Eye,
                if (hideWatched) "Show watched" else "Hide watched",
            ) { vm.setHideWatched(!hideWatched) }
            RoundIconButton(TabIcons.Refresh, "Refresh", enabled = !syncing, onClick = vm::refresh)
        }
        // Una sola fila: Latest, Watch later, poi (dopo una lineetta) i gruppi.
        LazyRow(
            contentPadding = PillRowPadding,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 8.dp, bottom = 10.dp),
        ) {
            item(key = "latest") { Pill("Latest", selected = mode == HomeMode.Latest) { modeName = HomeMode.Latest.name } }
            item(key = "later") {
                Pill(if (later.isEmpty()) "Watch later" else "Watch later · ${later.size}", selected = mode == HomeMode.Later) {
                    modeName = HomeMode.Later.name
                }
            }
            item(key = "history") {
                Pill(if (history.isEmpty()) "History" else "History · ${history.size}", selected = mode == HomeMode.History) {
                    modeName = HomeMode.History.name
                }
            }
            item(key = "watched") { Pill("Watched", selected = mode == HomeMode.Watched) { modeName = HomeMode.Watched.name } }
            if (groups.isNotEmpty()) {
                item(key = "sep") {
                    Box(Modifier.padding(horizontal = 2.dp).width(1.dp).height(22.dp).background(MaterialTheme.colorScheme.outlineVariant))
                }
                items(groups, key = { "g" + it.id }) { g ->
                    Pill(g.name, selected = group == g.id) { groupPick = if (group == g.id) null else g.id }
                }
            }
        }
        SyncBanner(status, onRetry = vm::refresh)
        PullToRefreshBox(isRefreshing = syncing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            val list = videos
            when {
                list == null -> Unit
                list.isEmpty() && mode == HomeMode.History -> CenteredBox {
                    Text("History is empty. Videos you start and don't finish show up here, ready to resume.", textAlign = TextAlign.Center)
                }
                list.isEmpty() && mode == HomeMode.Watched -> CenteredBox {
                    Text("Nothing finished yet. A video moves here when you watch past 90% of it, or mark it as watched.", textAlign = TextAlign.Center)
                }
                list.isEmpty() && showLater -> CenteredBox {
                    Text(
                        if (group != null) "No videos from this group in Watch later."
                        else "Watch later is empty. Long-press a video and choose \"Watch later\".",
                        textAlign = TextAlign.Center,
                    )
                }
                list.isEmpty() && group != null -> CenteredBox {
                    Text(
                        "No videos for this group. Add channels to it from Channels by long-pressing a channel.",
                        textAlign = TextAlign.Center,
                    )
                }
                list.isEmpty() && syncing -> CenteredBox { CircularProgressIndicator() }
                list.isEmpty() -> CenteredBox {
                    Text(
                        if (hideWatched) "You've seen everything. Tap the eye up top to show watched videos too."
                        else "No saved videos. Pull down to refresh.",
                        textAlign = TextAlign.Center,
                    )
                }
                else -> {
                    val zone = remember { java.time.ZoneId.systemDefault() }
                    // Timeline: il primo video in grande, poi gli altri raggruppati per giorno.
                    // In History e Watched i giorni sono quelli in cui li hai aperti o finiti, non quelli di uscita.
                    val rest = remember(list, mode) {
                        list.drop(1).groupBy { v ->
                            val at = when (mode) {
                                HomeMode.History -> v.openedAt ?: v.publishedAt
                                HomeMode.Watched -> v.finishedAt ?: v.publishedAt
                                else -> v.publishedAt
                            }
                            Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
                        }
                    }
                    val line = MaterialTheme.colorScheme.outlineVariant
                    val idleDot = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    LazyColumn(Modifier.fillMaxSize(), state = listState) {
                        val hero = list.first()
                        item(key = hero.id, contentType = "hero") {
                            Column(Modifier.timelineRail(line, TimelineDot.Hero, idleDot).padding(start = TIMELINE_START, end = 20.dp, bottom = 18.dp)) {
                                Eyebrow(
                                    when (mode) {
                                        HomeMode.Latest -> "Latest"
                                        HomeMode.Later -> "Next up"
                                        HomeMode.History -> "Continue"
                                        HomeMode.Watched -> "Last finished"
                                    },
                                    Modifier.padding(top = 2.dp, bottom = 8.dp),
                                )
                                VideoCardWithMenu(hero, vm, onClick = { vm.open(context, hero) }, padding = PaddingValues(0.dp))
                            }
                        }
                        rest.forEach { (day, dayVideos) ->
                            item(key = "day-$day", contentType = "day") {
                                Eyebrow(
                                    dayLabel(day),
                                    Modifier.fillMaxWidth().timelineRail(line, TimelineDot.Small, idleDot)
                                        .padding(start = TIMELINE_START, end = 20.dp, bottom = 6.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            items(dayVideos, key = { it.id }, contentType = { "video" }) { video ->
                                Box(Modifier.timelineRail(line, null, idleDot)) {
                                    VideoCardWithMenu(
                                        video, vm, onClick = { vm.open(context, video) }, thumbWidth = 128.dp,
                                        padding = PaddingValues(start = TIMELINE_START, end = 20.dp, top = 8.dp, bottom = 8.dp),
                                    )
                                }
                            }
                        }
                        if (mode == HomeMode.History) item(key = "clear") {
                            TextButton(onClick = { confirmClear = true }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                Text("Clear history", color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                        item {
                            Text(
                                lastSync?.let {
                                    "Refreshed ${timeAgo(Instant.ofEpochMilli(it.at))} · last refresh: ${it.units} quota units"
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
    if (confirmClear) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear history?") },
            text = { Text("Started videos leave History and forget where you stopped. Watched stays as it is.") },
            confirmButton = { TextButton(onClick = { vm.clearHistory(); confirmClear = false }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

private enum class HomeMode { Latest, Later, History, Watched }

private val headerDate = java.time.format.DateTimeFormatter.ofPattern("EEE, MMM d", java.util.Locale.ENGLISH)

/** Distanza da sinistra del contenuto nella timeline: margine, binario e spazio. */
private val TIMELINE_START = 46.dp

private enum class TimelineDot { Hero, Small }

/** Disegna il binario della timeline a sinistra: una linea verticale e, se serve, il pallino. */
private fun Modifier.timelineRail(line: Color, dot: TimelineDot?, idleDot: Color): Modifier = drawBehind {
    val x = 27.dp.toPx()
    val dotY = 10.dp.toPx()
    val r = when (dot) {
        TimelineDot.Hero -> 6.dp.toPx()
        TimelineDot.Small -> 4.dp.toPx()
        null -> 0f
    }
    val top = if (dot == null) 0f else dotY + r + 6.dp.toPx()
    drawLine(line, Offset(x, top), Offset(x, size.height), strokeWidth = 2.dp.toPx())
    when (dot) {
        TimelineDot.Hero -> {
            drawCircle(Yaru.Orange.copy(alpha = 0.22f), r + 4.dp.toPx(), Offset(x, dotY))
            drawCircle(Yaru.Orange, r, Offset(x, dotY))
        }
        TimelineDot.Small -> drawCircle(idleDot, r, Offset(x, dotY - 4.dp.toPx()))
        null -> Unit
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
            TextButton(onClick = onRetry) { Text("Retry") }
        }
        SyncStatus.Idle -> Unit
    }
}

/** Scheda video con il menu della pressione lunga: visto / non visto e Guarda dopo. */
@Composable
fun VideoCardWithMenu(
    video: VideoEntity,
    vm: FeedViewModel,
    onClick: () -> Unit,
    thumbWidth: Dp? = null,
    padding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
) {
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Box {
        VideoCard(
            video,
            thumbWidth = thumbWidth,
            padding = padding,
            onClick = onClick,
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                menu = true
            },
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(if (video.finishedAt != null) "Mark as unwatched" else "Mark as watched") },
                onClick = { menu = false; vm.toggleWatched(video) },
            )
            if (video.openedAt != null && video.finishedAt == null) {
                DropdownMenuItem(
                    text = { Text("Remove from History") },
                    onClick = { menu = false; vm.removeFromHistory(video) },
                )
            }
            DropdownMenuItem(
                text = { Text(if (video.watchLaterAt == null) "Watch later" else "Remove from Watch later") },
                onClick = { menu = false; vm.toggleWatchLater(video) },
            )
            DropdownMenuItem(
                text = { Text("Not interested") },
                onClick = {
                    menu = false
                    vm.hide(video)
                    android.widget.Toast.makeText(context, "Hidden. Restore it from Settings > Hidden videos.", android.widget.Toast.LENGTH_SHORT).show()
                },
            )
            DropdownMenuItem(
                text = { Text("Listen in YouTube Music") },
                onClick = { menu = false; vm.openInMusic(context, video) },
            )
            // Per i video che YouTube Music rifiuta ("Song unavailable"): con Premium anche l'app YouTube
            // continua a schermo bloccato.
            DropdownMenuItem(
                text = { Text("Open in YouTube app") },
                onClick = { menu = false; vm.openInYouTubeApp(context, video) },
            )
        }
    }
}

/**
 * Scheda di un video. Senza [thumbWidth] è la scheda grande (miniatura a tutta larghezza);
 * con [thumbWidth] è una riga con la miniatura a sinistra.
 */
@Composable
fun VideoCard(
    video: VideoEntity,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    thumbWidth: Dp? = null,
    padding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
) {
    val meta = "${video.channelTitle} · ${timeAgo(Instant.ofEpochMilli(video.publishedAt))}"
    val clickable = Modifier.fillMaxWidth()
        .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        // Grigi i finiti e quelli tolti da New senza aprirli; quelli in corso restano accesi con la barra.
        .alpha(if (video.watched && (video.finishedAt != null || video.openedAt == null)) 0.55f else 1f)
        .padding(padding)
    if (thumbWidth == null) {
        Column(clickable) {
            Box(Modifier.clip(RoundedCornerShape(14.dp))) {
                AsyncImage(
                    model = video.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
                if (video.finishedAt != null) ThumbBadge("WATCHED", Modifier.align(Alignment.TopStart).padding(8.dp), size = 10)
                if (video.membersOnly) ThumbBadge("MEMBERS", Modifier.align(Alignment.BottomStart).padding(8.dp), size = 10, background = Yaru.Orange)
                if (video.durationSeconds > 0) {
                    ThumbBadge(formatDuration(video.durationSeconds), Modifier.align(Alignment.BottomEnd).padding(8.dp), size = 12)
                }
                ProgressStrip(video, Modifier.align(Alignment.BottomStart))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                video.title, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(meta, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ResumeLine(video)
            if (video.watchLaterAt != null) {
                Spacer(Modifier.height(6.dp))
                OutlineTag("Watch later")
            }
        }
    } else {
        Row(clickable, verticalAlignment = Alignment.Top) {
            Box(Modifier.clip(RoundedCornerShape(10.dp))) {
                AsyncImage(
                    model = video.thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.width(thumbWidth).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
                if (video.finishedAt != null) ThumbBadge("WATCHED", Modifier.align(Alignment.TopStart).padding(5.dp), size = 10)
                if (video.membersOnly) ThumbBadge("MEMBERS", Modifier.align(Alignment.BottomStart).padding(5.dp), size = 9, background = Yaru.Orange)
                if (video.durationSeconds > 0) {
                    ThumbBadge(formatDuration(video.durationSeconds), Modifier.align(Alignment.BottomEnd).padding(5.dp))
                }
                ProgressStrip(video, Modifier.align(Alignment.BottomStart))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    video.title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(meta, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ResumeLine(video)
                if (video.watchLaterAt != null) {
                    Spacer(Modifier.height(6.dp))
                    OutlineTag("Watch later")
                }
            }
        }
    }
}

/** Barra arancione in fondo alla miniatura: quanto del video si è già visto. */
@Composable
private fun ProgressStrip(video: VideoEntity, modifier: Modifier) {
    if (!video.inProgress || video.durationSeconds <= 0) return
    val fraction = (video.positionSeconds.toFloat() / video.durationSeconds).coerceIn(0.02f, 1f)
    Box(modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.35f))) {
        Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(Yaru.Orange))
    }
}

/** "RESUME AT 12:34" sotto i video iniziati. */
@Composable
private fun ResumeLine(video: VideoEntity) {
    if (!video.inProgress) return
    Spacer(Modifier.height(5.dp))
    Eyebrow("Resume at ${formatDuration(video.positionSeconds)}", size = 10)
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
        minutes < 1 -> "just now"
        minutes < 60 -> if (minutes == 1L) "1 min ago" else "$minutes min ago"
        d.toHours() < 24 -> if (d.toHours() == 1L) "1 h ago" else "${d.toHours()} h ago"
        d.toDays() < 30 -> if (d.toDays() == 1L) "yesterday" else "${d.toDays()} days ago"
        d.toDays() < 365 -> (d.toDays() / 30).let { if (it == 1L) "1 month ago" else "$it months ago" }
        else -> (d.toDays() / 365).let { if (it == 1L) "1 year ago" else "$it years ago" }
    }
}
