package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.surrejeje2020.iscrizioni.data.FeedRepository
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** I numeri delle statistiche, calcolati da History e Watched. */
private data class Stats(
    val weeks: List<Pair<LocalDate, Long>>,
    val finishedThisWeek: Int,
    val topChannels: List<Triple<String, String, Long>>,
    val ignored: List<Triple<String, String, Int>>,
    val tracked: Int,
)

private const val DAY_MS = 24L * 60 * 60 * 1000

private suspend fun computeStats(repo: FeedRepository): Stats {
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()
    val activity = repo.activity()
    val titles = repo.channelsNow().associate { it.id to it.title }
    // Tempo guardato: la durata per i finiti, il punto raggiunto per quelli in corso (una stima).
    fun seconds(v: io.github.surrejeje2020.iscrizioni.db.VideoEntity) = if (v.finishedAt != null) v.durationSeconds else v.positionSeconds
    fun at(v: io.github.surrejeje2020.iscrizioni.db.VideoEntity) = v.finishedAt ?: v.openedAt ?: 0L
    fun monday(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    val thisMonday = monday(now)
    val weekStarts = (7 downTo 0).map { thisMonday.minusWeeks(it.toLong()) }
    val byWeek = activity.groupBy { monday(at(it)) }.mapValues { (_, vs) -> vs.sumOf(::seconds) }
    val weeks = weekStarts.map { it to (byWeek[it] ?: 0L) }

    val finishedThisWeek = activity.count { it.finishedAt != null && monday(it.finishedAt) == thisMonday }

    val month = now - 30 * DAY_MS
    val topChannels = activity.filter { at(it) > month }.groupBy { it.channelId }
        .map { (id, vs) -> Triple(id, titles[id] ?: vs.first().channelTitle, vs.sumOf(::seconds)) }
        .filter { it.third > 0 }.sortedByDescending { it.third }.take(5)

    // Canali che pubblicano ma che non apri da 90 giorni: candidati per disiscriversi.
    val quarter = now - 90 * DAY_MS
    val opened = activity.filter { at(it) > quarter }.map { it.channelId }.toSet()
    val ignored = repo.publishedSince(quarter).filter { it.count >= 2 && it.channelId !in opened && it.channelId in titles }
        .map { Triple(it.channelId, titles.getValue(it.channelId), it.count) }
        .sortedByDescending { it.third }.take(15)

    return Stats(weeks, finishedThisWeek, topChannels, ignored, activity.size)
}

fun formatWatchTime(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    return when {
        h > 0 && m > 0 -> "$h h $m min"
        h > 0 -> "$h h"
        else -> "$m min"
    }
}

private val weekLabel = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** Statistiche: tempo guardato per settimana, canali più guardati e canali che non apri mai. */
@Composable
fun StatsScreen(
    repo: FeedRepository, onBack: () -> Unit, onOpenChannel: (String) -> Unit,
    scroll: androidx.compose.foundation.ScrollState = rememberScrollState(),
) {
    val stats by produceState<Stats?>(null) { value = computeStats(repo) }
    Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(TabIcons.Back, "Back", onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Column {
                Eyebrow("From History and Watched", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Statistics", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
        val s = stats ?: return@Column
        Column(Modifier.padding(horizontal = 20.dp)) {
            if (s.tracked == 0) {
                Text(
                    "Nothing to count yet. Statistics start from build 39: open and finish a few videos and come back.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 24.dp),
                )
                return@Column
            }
            // Il numero principale: questa settimana.
            Spacer(Modifier.height(24.dp))
            Eyebrow("This week")
            Text(formatWatchTime(s.weeks.last().second), fontSize = 40.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                if (s.finishedThisWeek == 1) "1 video finished" else "${s.finishedThisWeek} videos finished",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))
            WeekBars(s.weeks)

            SectionHeader("Most watched · 30 days")
            if (s.topChannels.isEmpty()) {
                Text("No watching in the last 30 days.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            s.topChannels.forEach { (id, title, secs) ->
                StatRow(title, formatWatchTime(secs)) { onOpenChannel(id) }
            }

            SectionHeader("Channels you don't open · 90 days")
            Text(
                "They posted videos, but you haven't opened any. Good candidates to unsubscribe.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            if (s.ignored.isEmpty()) {
                Text("None: you open something from every active channel.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            s.ignored.forEach { (id, title, count) ->
                StatRow(title, "$count new") { onOpenChannel(id) }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Spacer(Modifier.height(32.dp))
    Eyebrow(text, size = 12)
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun StatRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value, style = TextStyle(fontFamily = UbuntuSansMono, fontWeight = FontWeight.Bold, fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Le ultime 8 settimane: una colonna per settimana, un solo colore (è una sola grandezza).
 * Il valore si legge sopra la colonna scelta (all'inizio questa settimana); un tocco ne sceglie un'altra.
 */
@Composable
private fun WeekBars(weeks: List<Pair<LocalDate, Long>>) {
    var selected by androidx.compose.runtime.remember { mutableIntStateOf(weeks.lastIndex) }
    val max = (weeks.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
    val selectedWeek = weeks[selected]
    Text(
        "Week of ${weekLabel.format(selectedWeek.first)}: ${formatWatchTime(selectedWeek.second)}",
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        weeks.forEachIndexed { i, (_, secs) ->
            Box(
                Modifier.weight(1f).fillMaxHeight().clickable { selected = i },
                contentAlignment = Alignment.BottomCenter,
            ) {
                val fraction = (secs.toFloat() / max).coerceIn(0f, 1f)
                Box(
                    Modifier.fillMaxWidth(0.6f).fillMaxHeight(if (secs > 0) fraction.coerceAtLeast(0.03f) else 0.015f)
                        .background(
                            if (i == selected) Yaru.Orange else Yaru.Orange.copy(alpha = 0.45f),
                            RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp),
                        ),
                )
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        weeks.forEachIndexed { i, (start, _) ->
            Text(
                if (i == weeks.lastIndex) "now" else weekLabel.format(start),
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 1,
                style = TextStyle(fontFamily = UbuntuSansMono, fontSize = 9.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
