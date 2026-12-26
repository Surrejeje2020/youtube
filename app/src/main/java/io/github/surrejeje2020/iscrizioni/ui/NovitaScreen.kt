package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Done
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.surrejeje2020.iscrizioni.data.SyncStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Novità: i video non ancora visti, raggruppati per giorno di uscita. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovitaScreen(vm: FeedViewModel = viewModel()) {
    val context = LocalContext.current
    val unwatched by vm.repo.unwatched.collectAsState(initial = null)
    val groups by vm.repo.groups.collectAsState(initial = emptyList())
    val members by vm.repo.groupMembers.collectAsState(initial = emptyList())
    var groupPick by rememberSaveable { mutableStateOf<Long?>(null) }
    val group = groupPick?.takeIf { id -> groups.any { it.id == id } }
    // Con un gruppo scelto, Novità mostra solo i video dei suoi canali (e "segna tutto" vale solo per quelli).
    val allVideos = remember(unwatched, members, group) {
        if (group == null) unwatched
        else members.filter { it.groupId == group }.map { it.channelId }.toSet().let { ids -> unwatched?.filter { it.channelId in ids } }
    }
    var channelFilter by rememberSaveable { mutableStateOf<String?>(null) }
    // Canali con video da vedere, i più carichi per primi.
    val channelsWithNew = remember(allVideos) {
        allVideos.orEmpty().groupBy { it.channelId }
            .map { (id, vs) -> Triple(id, vs.first().channelTitle, vs.size) }
            .sortedWith(compareByDescending<Triple<String, String, Int>> { it.third }.thenBy { it.second.lowercase() })
    }
    // Se il canale scelto non ha più video da vedere, il filtro si toglie da solo.
    val activeFilter = channelFilter?.takeIf { f -> channelsWithNew.any { it.first == f } }
    val listState = androidx.compose.runtime.saveable.rememberSaveable(groupPick, activeFilter, saver = androidx.compose.foundation.lazy.LazyListState.Saver) { androidx.compose.foundation.lazy.LazyListState() }
    val videos = remember(allVideos, activeFilter) {
        allVideos?.let { all -> if (activeFilter == null) all else all.filter { it.channelId == activeFilter } }
    }
    val status by vm.repo.status.collectAsState()
    val syncing = status is SyncStatus.Running
    val zone = remember { ZoneId.systemDefault() }
    var confirmAll by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("New", eyebrow = videos?.let { "${it.size} to watch" }) {
            PillButton("All seen", TabIcons.AllSeen, enabled = !videos.isNullOrEmpty()) { confirmAll = true }
        }
        Spacer(Modifier.height(6.dp))
        GroupChips(groups, group) { groupPick = it; channelFilter = null }
        if (channelsWithNew.size > 1) {
            LazyRow(
                contentPadding = PillRowPadding,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
            ) {
                items(channelsWithNew, key = { it.first }) { (id, title, count) ->
                    CountChip(title, count, selected = activeFilter == id) {
                        channelFilter = if (activeFilter == id) null else id
                    }
                }
            }
        }
        SyncBanner(status, onRetry = vm::refresh)
        PullToRefreshBox(isRefreshing = syncing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            val list = videos
            when {
                list == null -> Unit
                list.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("Nothing new: you've seen everything.", textAlign = TextAlign.Center)
                }
                else -> {
                    val byDay = remember(list) { list.groupBy { Instant.ofEpochMilli(it.publishedAt).atZone(zone).toLocalDate() } }
                    LazyColumn(Modifier.fillMaxSize(), state = listState) {
                        byDay.forEach { (day, dayVideos) ->
                            item(key = "day-$day", contentType = "day") { DayHeader(day, dayVideos.size) }
                            items(dayVideos, key = { it.id }, contentType = { "video" }) { video ->
                                SwipeToWatch(onSwiped = { vm.markWatched(video) }) {
                                    VideoCardWithMenu(video, vm, onClick = { vm.open(context, video) }, thumbWidth = 150.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val list = videos
    if (confirmAll && !list.isNullOrEmpty()) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text("Mark all as watched") },
            text = {
                val channelTitle = list.first().channelTitle
                Text(
                    when {
                        activeFilter != null && list.size == 1 -> "The video from $channelTitle becomes watched."
                        activeFilter != null -> "The ${list.size} videos from $channelTitle become watched. Other channels stay as they are."
                        group != null -> "The ${list.size} videos in this group become watched. Other channels stay as they are."
                        list.size == 1 -> "The video in New becomes watched."
                        else -> "The ${list.size} videos in New become watched. After that only new videos show up."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (activeFilter == null && group == null) vm.markAllWatched(list) else vm.markChannelWatched(list)
                    confirmAll = false
                }) { Text("Mark as watched") }
            },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("Cancel") } },
        )
    }
}

/** Uno swipe a destra o a sinistra segna il video come visto. */
@Composable
private fun SwipeToWatch(onSwiped: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = state,
        onDismiss = { onSwiped() },
        backgroundContent = {
            Row(
                Modifier.fillMaxSize().background(Yaru.Aubergine).padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (state.dismissDirection == SwipeToDismissBoxValue.EndToStart)
                    Arrangement.End else Arrangement.Start,
            ) {
                Icon(TabIcons.Check, contentDescription = null, tint = Color.White)
                Text(
                    "  Watched",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                )
            }
        },
    ) {
        Box(Modifier.background(MaterialTheme.colorScheme.surface)) { content() }
    }
}

/** Intestazione del giorno: nome grande, data e numero in mono, poi una linea. */
@Composable
private fun DayHeader(day: LocalDate, count: Int) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val today = LocalDate.now()
        val name = when (day) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> weekdayFormat.format(day)
        }
        Text(name, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.width(10.dp))
        Eyebrow(
            (if (day.year == today.year) shortDayFormat else shortDayYearFormat).format(day) + " · $count",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            size = 12,
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).height(2.dp).background(MaterialTheme.colorScheme.outlineVariant))
    }
}

private val weekdayFormat = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
private val shortDayFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val shortDayYearFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

private val dayFormat = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH)
private val dayYearFormat = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH)

/** "Today", "Yesterday", oppure "lunedì 14 dicembre" (con l'anno se non è quello in corso). */
fun dayLabel(day: LocalDate, today: LocalDate = LocalDate.now()): String = when (day) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> (if (day.year == today.year) dayFormat else dayYearFormat).format(day)
        .replaceFirstChar { it.titlecase(Locale.ENGLISH) }
}
