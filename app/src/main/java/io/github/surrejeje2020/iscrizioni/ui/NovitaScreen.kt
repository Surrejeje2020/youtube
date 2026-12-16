package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
    val haptics = LocalHapticFeedback.current
    val videos by vm.repo.unwatched.collectAsState(initial = null)
    val status by vm.repo.status.collectAsState()
    val syncing = status is SyncStatus.Running
    val zone = remember { ZoneId.systemDefault() }

    Column(Modifier.fillMaxSize()) {
        Text(
            "Novità",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
        )
        videos?.let {
            Text(
                if (it.size == 1) "1 video da vedere" else "${it.size} video da vedere",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
        SyncBanner(status, onRetry = vm::refresh)
        PullToRefreshBox(isRefreshing = syncing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            val list = videos
            when {
                list == null -> Unit
                list.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("Niente di nuovo: hai visto tutto.", textAlign = TextAlign.Center)
                }
                else -> {
                    val byDay = list.groupBy { Instant.ofEpochMilli(it.publishedAt).atZone(zone).toLocalDate() }
                    LazyColumn(Modifier.fillMaxSize()) {
                        byDay.forEach { (day, dayVideos) ->
                            item(key = "day-$day") { DayHeader(day, dayVideos.size) }
                            items(dayVideos, key = { it.id }) { video ->
                                VideoCard(
                                    video,
                                    onClick = { vm.open(context, video) },
                                    onLongClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        vm.toggleWatched(video)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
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

private val dayFormat = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)
private val dayYearFormat = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ITALIAN)

/** "Oggi", "Ieri", oppure "lunedì 14 dicembre" (con l'anno se non è quello in corso). */
fun dayLabel(day: LocalDate, today: LocalDate = LocalDate.now()): String = when (day) {
    today -> "Oggi"
    today.minusDays(1) -> "Ieri"
    else -> (if (day.year == today.year) dayFormat else dayYearFormat).format(day)
        .replaceFirstChar { it.titlecase(Locale.ITALIAN) }
}
