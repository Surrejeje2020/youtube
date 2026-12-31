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
import androidx.compose.material.icons.outlined.PersonRemove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import io.github.surrejeje2020.iscrizioni.data.Subscriptions
import kotlinx.coroutines.launch
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/** I video lunghi di un canale, dal più recente. All'apertura scarica i suoi ultimi 50. */
@Composable
fun ChannelDetailScreen(channelId: String, vm: FeedViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val channel by remember(channelId) { vm.repo.channel(channelId) }.collectAsState(initial = null)
    val listState = androidx.compose.runtime.saveable.rememberSaveable(channelId, saver = androidx.compose.foundation.lazy.LazyListState.Saver) { androidx.compose.foundation.lazy.LazyListState() }
    val videos by remember(channelId) { vm.repo.videosOfChannel(channelId) }.collectAsState(initial = null)
    var loading by remember(channelId) { mutableStateOf(true) }
    var errorMsg by remember(channelId) { mutableStateOf<String?>(null) }
    var confirmUnsubscribe by remember(channelId) { mutableStateOf(false) }
    var unsubscribing by remember(channelId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(channelId) {
        errorMsg = vm.repo.syncChannel(channelId)
        loading = false
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 20.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundIconButton(TabIcons.Back, "Back", onClick = onBack)
            Spacer(Modifier.width(12.dp))
            AsyncImage(
                model = channel?.avatarUrl,
                contentDescription = null,
                modifier = Modifier.size(42.dp).clip(CircleShape),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    channel?.title.orEmpty(),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                videos?.let { Eyebrow("${it.size} saved videos", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (loading || unsubscribing) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            } else {
                val member = channel?.member == true
                IconButton(onClick = { channel?.let { vm.setMember(context, it.id, it.title, !member) } }) {
                    Icon(
                        if (member) TabIcons.MemberOn else TabIcons.Member,
                        contentDescription = if (member) "I'm not a member" else "I'm a member",
                        tint = if (member) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                    )
                }
                val bell = channel?.bell == true
                IconButton(onClick = { channel?.let { vm.setBell(context, it.id, it.title, !bell) } }) {
                    Icon(
                        if (bell) TabIcons.BellOn else TabIcons.Bell,
                        contentDescription = if (bell) "Turn off notifications" else "Turn on notifications",
                        tint = if (bell) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                    )
                }
                IconButton(onClick = { confirmUnsubscribe = true }) {
                    Icon(Icons.Outlined.PersonRemove, contentDescription = "Unsubscribe")
                }
            }
        }
        errorMsg?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        val list = videos
        when {
            list == null -> Unit
            list.isEmpty() && loading -> Unit
            list.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("This channel has no long videos.", textAlign = TextAlign.Center)
            }
            else -> LazyColumn(Modifier.fillMaxSize(), state = listState) {
                items(list, key = { it.id }, contentType = { "video" }) { video ->
                    VideoCardWithMenu(video, vm, onClick = { vm.open(context, video) }, thumbWidth = 150.dp)
                }
            }
        }
    }

    if (confirmUnsubscribe) {
        val title = channel?.title.orEmpty()
        UnsubscribeDialog(
            title = title,
            onDismiss = { confirmUnsubscribe = false },
            onConfirm = {
                confirmUnsubscribe = false
                unsubscribing = true
                scope.launch {
                    val error = Subscriptions.unsubscribe(context, channelId)
                    unsubscribing = false
                    if (error == null) {
                        android.widget.Toast.makeText(context, "You no longer follow $title.", android.widget.Toast.LENGTH_LONG).show()
                        onBack()
                    } else {
                        errorMsg = error
                    }
                }
            },
        )
    }
}

/** Conferma prima di disiscriversi: la usano la pagina del canale e l'elenco Canali. */
@Composable
fun UnsubscribeDialog(title: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Unsubscribe from $title?") },
        text = { Text("The channel disappears from the app and from your YouTube subscriptions, with its saved videos.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Unsubscribe") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
