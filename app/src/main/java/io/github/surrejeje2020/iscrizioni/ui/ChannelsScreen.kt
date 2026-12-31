package io.github.surrejeje2020.iscrizioni.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import io.github.surrejeje2020.iscrizioni.data.Subscriptions
import kotlinx.coroutines.launch
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import io.github.surrejeje2020.iscrizioni.data.SyncStatus
import io.github.surrejeje2020.iscrizioni.db.ChannelWithStats
import java.time.Instant

/** Ordinamenti dell'elenco dei canali. */
enum class ChannelSort(val label: String) {
    UltimoVideo("Latest video"),
    Nome("Name"),
    Silenziosi("Quiet the longest"),
    NonVisti("Most unwatched"),
}

private fun List<ChannelWithStats>.sortedBy(sort: ChannelSort): List<ChannelWithStats> {
    val byName = compareBy<ChannelWithStats> { it.channel.title.lowercase() }
    return when (sort) {
        ChannelSort.UltimoVideo -> sortedWith(compareByDescending<ChannelWithStats> { it.channel.lastVideoAt ?: Long.MIN_VALUE }.then(byName))
        ChannelSort.Nome -> sortedWith(byName)
        // Prima chi non ha video lunghi, poi chi tace da più tempo.
        ChannelSort.Silenziosi -> sortedWith(compareBy<ChannelWithStats> { it.channel.lastVideoAt ?: Long.MIN_VALUE }.then(byName))
        ChannelSort.NonVisti -> sortedWith(compareByDescending<ChannelWithStats> { it.unwatched }.then(byName))
    }
}

/** Un canale è dormiente se l'ultimo video lungo è di oltre 6 mesi fa, o se non ne ha. */
private const val DORMANT_MS = 182L * 24 * 60 * 60 * 1000

private fun ChannelWithStats.isDormant(now: Long) = channel.lastVideoAt.let { it == null || now - it > DORMANT_MS }

/** Le iscrizioni salvate sul telefono (stessa sincronizzazione della Home). */
@Composable
fun ChannelsScreen(vm: FeedViewModel = viewModel()) {
    val all by vm.repo.channelsWithStats.collectAsState(initial = null)
    var sort by rememberSaveable { mutableStateOf(ChannelSort.UltimoVideo) }
    var query by rememberSaveable { mutableStateOf("") }
    var openChannel by rememberSaveable { mutableStateOf<String?>(null) }
    var showStats by rememberSaveable { mutableStateOf(false) }
    // Prima dei "return": restano in memoria mentre è aperto un canale o le statistiche.
    var dormantOnly by rememberSaveable { mutableStateOf(false) }
    var bellOnly by rememberSaveable { mutableStateOf(false) }
    val listState = androidx.compose.runtime.saveable.rememberSaveable(sort, query, dormantOnly, bellOnly, saver = androidx.compose.foundation.lazy.LazyListState.Saver) { androidx.compose.foundation.lazy.LazyListState() }
    val statsScroll = androidx.compose.foundation.rememberScrollState()
    openChannel?.let { id ->
        BackHandler { openChannel = null }
        ChannelDetailScreen(id, vm, onBack = { openChannel = null })
        return
    }
    if (showStats) {
        BackHandler { showStats = false }
        StatsScreen(vm.repo, onBack = { showStats = false }, onOpenChannel = { openChannel = it }, scroll = statsScroll)
        return
    }
    val now = remember(all) { System.currentTimeMillis() }
    val dormantCount = remember(all) { all?.count { it.isDormant(now) } ?: 0 }
    val bellCount = remember(all) { all?.count { it.channel.bell } ?: 0 }
    val channels = remember(all, sort, query, dormantOnly, bellOnly) {
        all?.filter { query.isBlank() || it.channel.title.contains(query.trim(), ignoreCase = true) }
            ?.filter { !dormantOnly || it.isDormant(now) }
            ?.filter { !bellOnly || it.channel.bell }
            ?.sortedBy(sort)
    }
    val status by vm.repo.status.collectAsState()
    val syncing = status is SyncStatus.Running
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var askUnsubscribe by remember { mutableStateOf<ChannelWithStats?>(null) }
    var unsubscribing by remember { mutableStateOf<String?>(null) }
    var groupsFor by remember { mutableStateOf<ChannelWithStats?>(null) }
    val groups by vm.repo.groups.collectAsState(initial = emptyList())
    val members by vm.repo.groupMembers.collectAsState(initial = emptyList())
    // Nomi dei gruppi di ogni canale, da mostrare sotto il titolo.
    val groupNames = remember(groups, members) {
        val names = groups.associate { it.id to it.name }
        members.groupBy { it.channelId }.mapValues { (_, ms) -> ms.mapNotNull { names[it.groupId] }.sorted() }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            "Channels",
            eyebrow = all?.let {
                val shown = channels?.size ?: 0
                if (query.isBlank() && !dormantOnly && !bellOnly) "${it.size} subscriptions" else "$shown of ${it.size} subscriptions"
            },
        ) {
            RoundIconButton(TabIcons.Stats, "Statistics") { showStats = true }
            RoundIconButton(TabIcons.Refresh, "Refresh subscriptions", enabled = !syncing, onClick = vm::refreshSubscriptions)
        }
        SyncBanner(status, onRetry = vm::refreshSubscriptions)
        // Ricerca a pillola, come nel mock-up.
        Row(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp).fillMaxWidth().height(46.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                .padding(start = 16.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(TabIcons.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text("Search a channel", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = UbuntuSans, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(Yaru.Orange),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                Icon(TabIcons.Close, contentDescription = "Clear", modifier = Modifier.size(20.dp))
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChannelSort.entries.take(1).forEach { s -> Pill(s.label, selected = sort == s) { sort = s } }
            Pill("Bell · $bellCount", selected = bellOnly, leading = TabIcons.Bell) { bellOnly = !bellOnly }
            Pill("Dormant · $dormantCount", selected = dormantOnly, leading = TabIcons.Moon) { dormantOnly = !dormantOnly }
            ChannelSort.entries.drop(1).forEach { s -> Pill(s.label, selected = sort == s) { sort = s } }
        }
        if (dormantOnly) {
            Text(
                "Channels with no long videos for over 6 months. Long-press a channel and choose Unsubscribe.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        val list = channels
        when {
            list == null -> Unit
            list.isEmpty() && syncing -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            list.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (query.isNotBlank()) "No channel contains \"${query.trim()}\"."
                    else if (bellOnly) "No channels with the bell on. Long-press a channel and choose \"Turn on notifications\"."
                    else if (dormantOnly) "No dormant channels: all of them posted in the last 6 months."
                    else "No subscriptions saved. If you haven't yet, in Settings save your YouTube " +
                        "key and your channel, then tap Refresh up here.",
                    textAlign = TextAlign.Center,
                )
            }
            else -> LazyColumn(Modifier.fillMaxSize(), state = listState) {
                items(list, key = { it.channel.id }, contentType = { "channel" }) { item ->
                    ChannelRow(
                        item,
                        busy = unsubscribing == item.channel.id,
                        onClick = { openChannel = item.channel.id },
                        groupNames = groupNames[item.channel.id].orEmpty(),
                        onLongPress = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                        onGroups = { groupsFor = item },
                        onBell = { vm.setBell(context, item.channel.id, item.channel.title, !item.channel.bell) },
                        onMember = { vm.setMember(context, item.channel.id, item.channel.title, !item.channel.member) },
                        onUnsubscribe = { if (unsubscribing == null) askUnsubscribe = item },
                    )
                }
            }
        }
    }

    groupsFor?.let { item ->
        GroupsDialog(item.channel.id, item.channel.title, vm, onDismiss = { groupsFor = null })
    }
    askUnsubscribe?.let { item ->
        val title = item.channel.title
        UnsubscribeDialog(
            title = title,
            onDismiss = { askUnsubscribe = null },
            onConfirm = {
                askUnsubscribe = null
                unsubscribing = item.channel.id
                scope.launch {
                    val error = Subscriptions.unsubscribe(context, item.channel.id)
                    unsubscribing = null
                    android.widget.Toast.makeText(
                        context,
                        error ?: "You no longer follow $title.",
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelRow(
    item: ChannelWithStats,
    busy: Boolean,
    groupNames: List<String>,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onGroups: () -> Unit,
    onBell: () -> Unit,
    onMember: () -> Unit,
    onUnsubscribe: () -> Unit,
) {
    val ch = item.channel
    var menu by remember { mutableStateOf(false) }
    Box {
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Groups…") }, onClick = { menu = false; onGroups() })
            DropdownMenuItem(
                text = { Text(if (ch.bell) "Turn off notifications" else "Turn on notifications") },
                onClick = { menu = false; onBell() },
            )
            DropdownMenuItem(
                text = { Text(if (ch.member) "I'm not a member" else "I'm a member (members-only videos)") },
                onClick = { menu = false; onMember() },
            )
            DropdownMenuItem(
                text = { Text("Unsubscribe", color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold) },
                onClick = { menu = false; onUnsubscribe() },
            )
        }
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = { onLongPress(); menu = true }).padding(horizontal = 20.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = ch.avatarUrl,
                contentDescription = null,
                modifier = Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        ch.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (ch.member) {
                        Spacer(Modifier.width(6.dp))
                        Icon(TabIcons.MemberOn, contentDescription = "Member", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(15.dp))
                    }
                    if (ch.bell) {
                        Spacer(Modifier.width(6.dp))
                        Icon(TabIcons.BellOn, contentDescription = "Notifications on", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(15.dp))
                    }
                }
                Text(
                    (ch.lastVideoAt?.let { "Latest video ${timeAgo(Instant.ofEpochMilli(it))}" } ?: "No long videos found") +
                        (if (groupNames.isEmpty()) "" else " · " + groupNames.joinToString(", ")),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (busy) {
                Spacer(Modifier.width(8.dp))
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else if (item.unwatched > 0) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "${item.unwatched}",
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    style = TextStyle(fontFamily = UbuntuSansMono, fontWeight = FontWeight.Bold, fontSize = 12.sp),
                    modifier = Modifier.background(Yaru.Orange, CircleShape).widthIn(min = 26.dp).padding(horizontal = 7.dp, vertical = 4.dp),
                )
            }
        }
    }
}
