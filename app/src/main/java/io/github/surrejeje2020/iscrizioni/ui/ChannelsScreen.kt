package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.foundation.layout.Box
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

/** Le iscrizioni salvate sul telefono (stessa sincronizzazione della Home). */
@Composable
fun ChannelsScreen(vm: FeedViewModel = viewModel()) {
    val channels by vm.repo.channelsWithStats.collectAsState(initial = null)
    val status by vm.repo.status.collectAsState()
    val syncing = status is SyncStatus.Running

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Canali", style = MaterialTheme.typography.headlineMedium)
                channels?.let { Text("${it.size} iscrizioni", style = MaterialTheme.typography.bodyMedium) }
            }
            IconButton(onClick = vm::refreshSubscriptions, enabled = !syncing) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Aggiorna")
            }
        }
        SyncBanner(status, onRetry = vm::refreshSubscriptions)
        val list = channels
        when {
            list == null -> Unit
            list.isEmpty() && syncing -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            list.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("Nessuna iscrizione salvata. Premi Aggiorna.", textAlign = TextAlign.Center)
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.channel.id }) { item -> ChannelRow(item) }
            }
        }
    }
}

@Composable
private fun ChannelRow(item: ChannelWithStats) {
    val ch = item.channel
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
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
                ch.lastVideoAt?.let { "Ultimo video: ${timeAgo(Instant.ofEpochMilli(it))}" } ?: "Nessun video lungo trovato",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (item.unwatched > 0) {
            Spacer(Modifier.width(8.dp))
            Badge(containerColor = MaterialTheme.colorScheme.primary) {
                Text("${item.unwatched}", modifier = Modifier.padding(horizontal = 2.dp))
            }
        }
    }
}
