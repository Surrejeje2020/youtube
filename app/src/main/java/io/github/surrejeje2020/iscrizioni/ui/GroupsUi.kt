package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.surrejeje2020.iscrizioni.db.ChannelGroupEntity

/** Fila di filtri per gruppo, in Home e in Novità. Non compare se non ci sono gruppi. */
@Composable
fun GroupChips(groups: List<ChannelGroupEntity>, selected: Long?, onSelect: (Long?) -> Unit) {
    if (groups.isEmpty()) return
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all-groups") {
            FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text("Tutti i canali") })
        }
        items(groups, key = { it.id }) { g ->
            FilterChip(
                selected = selected == g.id,
                onClick = { onSelect(if (selected == g.id) null else g.id) },
                label = { Text(g.name, maxLines = 1) },
            )
        }
    }
}

/** Sceglie i gruppi di un canale; da qui si creano ed eliminano anche i gruppi. */
@Composable
fun GroupsDialog(channelId: String, channelTitle: String, vm: FeedViewModel, onDismiss: () -> Unit) {
    val groups by vm.repo.groups.collectAsState(initial = emptyList())
    val members by vm.repo.groupMembers.collectAsState(initial = emptyList())
    val mine = remember(members, channelId) { members.filter { it.channelId == channelId }.map { it.groupId }.toSet() }
    var newName by remember { mutableStateOf("") }
    var toDelete by remember { mutableStateOf<ChannelGroupEntity?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Gruppi di $channelTitle") },
        text = {
            Column {
                if (groups.isEmpty()) {
                    Text("Nessun gruppo ancora. Scrivi un nome qui sotto, per esempio Musica o Scienza.")
                }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(groups, key = { it.id }) { g ->
                        val checked = g.id in mine
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.setInGroup(g.id, channelId, !checked) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { vm.setInGroup(g.id, channelId, it) })
                            Text(g.name, modifier = Modifier.weight(1f))
                            IconButton(onClick = { toDelete = g }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Elimina il gruppo ${g.name}")
                            }
                        }
                    }
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("Nuovo gruppo") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    val name = newName.trim()
                    val exists = groups.any { it.name.equals(name, ignoreCase = true) }
                    TextButton(
                        onClick = { vm.createGroupWith(name, channelId); newName = "" },
                        enabled = name.isNotEmpty() && !exists,
                    ) { Text("Crea") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fatto") } },
    )

    toDelete?.let { g ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Eliminare il gruppo ${g.name}?") },
            text = { Text("I canali restano seguiti: perdono solo questo gruppo.", style = MaterialTheme.typography.bodyMedium) },
            confirmButton = { TextButton(onClick = { vm.deleteGroup(g.id); toDelete = null }) { Text("Elimina") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Annulla") } },
        )
    }
}
