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
    val videos = remember(allVideos, activeFilter) {
        allVideos?.let { all -> if (activeFilter == null) all else all.filter { it.channelId == activeFilter } }
    }
    val status by vm.repo.status.collectAsState()
    val syncing = status is SyncStatus.Running
    val zone = remember { ZoneId.systemDefault() }
    var confirmAll by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("New", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = { confirmAll = true }, enabled = !videos.isNullOrEmpty()) {
                Icon(Icons.Outlined.DoneAll, contentDescription = "Mark all as watched")
            }
        }
        videos?.let {
            Text(
                if (it.size == 1) "1 video to watch" else "${it.size} videos to watch",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
        GroupChips(groups, group) { groupPick = it; channelFilter = null }
        if (channelsWithNew.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "all") {
                    FilterChip(
                        selected = activeFilter == null,
                        onClick = { channelFilter = null },
                        label = { Text("All · ${allVideos.orEmpty().size}") },
                    )
                }
                items(channelsWithNew, key = { it.first }) { (id, title, count) ->
                    FilterChip(
                        selected = activeFilter == id,
                        onClick = { channelFilter = if (activeFilter == id) null else id },
                        label = { Text("$title · $count", maxLines = 1) },
                    )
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
                    LazyColumn(Modifier.fillMaxSize()) {
                        byDay.forEach { (day, dayVideos) ->
                            item(key = "day-$day", contentType = "day") { DayHeader(day, dayVideos.size) }
                            items(dayVideos, key = { it.id }, contentType = { "video" }) { video ->
                                SwipeToWatch(onSwiped = { vm.markWatched(video) }) {
                                    VideoCardWithMenu(video, vm, onClick = { vm.open(context, video) })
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
                Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp))
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (state.dismissDirection == SwipeToDismissBoxValue.EndToStart)
                    Arrangement.End else Arrangement.Start,
            ) {
                Icon(Icons.Outlined.Done, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(
                    " Watched",
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        },
    ) {
        Box(Modifier.background(MaterialTheme.colorScheme.surface)) { content() }
    }
}

@Composable
private fun DayHeader(day: LocalDate, count: Int) {
    Text(
        "${dayLabel(day)} · $count",
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 2.dp),
    )
}

private val dayFormat = DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.ENGLISH)
private val dayYearFormat = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH)

/** "Today", "Yesterday", oppure "lunedì 14 dicembre" (con l'anno se non è quello in corso). */
fun dayLabel(day: LocalDate, today: LocalDate = LocalDate.now()): String = when (day) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> (if (day.year == today.year) dayFormat else dayYearFormat).format(day)
        .replaceFirstChar { it.titlecase(Locale.ENGLISH) }
}
