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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import io.github.surrejeje2020.iscrizioni.data.SyncStatus
import io.github.surrejeje2020.iscrizioni.db.ChannelWithStats
import androidx.compose.material3.Badge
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
    openChannel?.let { id ->
        BackHandler { openChannel = null }
        ChannelDetailScreen(id, vm, onBack = { openChannel = null })
        return
    }
    var dormantOnly by rememberSaveable { mutableStateOf(false) }
    val now = remember(all) { System.currentTimeMillis() }
    val dormantCount = remember(all) { all?.count { it.isDormant(now) } ?: 0 }
    val channels = remember(all, sort, query, dormantOnly) {
        all?.filter { query.isBlank() || it.channel.title.contains(query.trim(), ignoreCase = true) }
            ?.filter { !dormantOnly || it.isDormant(now) }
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
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Channels", style = MaterialTheme.typography.headlineMedium)
                all?.let {
                    val shown = channels?.size ?: 0
                    Text(
                        if (query.isBlank() && !dormantOnly) "${it.size} subscriptions" else "$shown of ${it.size} subscriptions",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            IconButton(onClick = vm::refreshSubscriptions, enabled = !syncing) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
            }
        }
        SyncBanner(status, onRetry = vm::refreshSubscriptions)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search a channel") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                    Icon(Icons.Outlined.Close, contentDescription = "Clear")
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = dormantOnly,
                onClick = { dormantOnly = !dormantOnly },
                label = { Text("Dormant · $dormantCount") },
            )
            ChannelSort.entries.forEach { s ->
                FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label) })
            }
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
                    else if (dormantOnly) "No dormant channels: all of them posted in the last 6 months."
                    else "No subscriptions saved. If you haven't yet, in Settings save your YouTube " +
                        "key and your channel, then tap Refresh up here.",
                    textAlign = TextAlign.Center,
                )
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.channel.id }, contentType = { "channel" }) { item ->
                    ChannelRow(
                        item,
                        busy = unsubscribing == item.channel.id,
                        onClick = { openChannel = item.channel.id },
                        groupNames = groupNames[item.channel.id].orEmpty(),
                        onLongPress = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                        onGroups = { groupsFor = item },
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
    onUnsubscribe: () -> Unit,
) {
    val ch = item.channel
    var menu by remember { mutableStateOf(false) }
    Box {
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Groups…") }, onClick = { menu = false; onGroups() })
            DropdownMenuItem(text = { Text("Unsubscribe") }, onClick = { menu = false; onUnsubscribe() })
        }
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = { onLongPress(); menu = true }).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = ch.avatarUrl,
                contentDescription = null,
                modifier = Modifier.size(44.dp).clip(CircleShape),
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(ch.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text(
                    (ch.lastVideoAt?.let { "Latest video ${timeAgo(Instant.ofEpochMilli(it))}" } ?: "No long videos found") +
                        (if (groupNames.isEmpty()) "" else " · " + groupNames.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (busy) {
                Spacer(Modifier.width(8.dp))
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else if (item.unwatched > 0) {
                Spacer(Modifier.width(8.dp))
                Badge(containerColor = MaterialTheme.colorScheme.primary) {
                    Text("${item.unwatched}", modifier = Modifier.padding(horizontal = 2.dp))
                }
            }
        }
    }
}
