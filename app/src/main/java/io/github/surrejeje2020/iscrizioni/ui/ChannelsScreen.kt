package io.github.surrejeje2020.iscrizioni.ui

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import io.github.surrejeje2020.iscrizioni.data.GoogleAuth
import io.github.surrejeje2020.iscrizioni.data.SettingsStore
import io.github.surrejeje2020.iscrizioni.data.YouTubeApi
import io.github.surrejeje2020.iscrizioni.data.YouTubeException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface ChannelsState {
    data object Loading : ChannelsState
    data object NotSignedIn : ChannelsState
    data class Error(val message: String) : ChannelsState
    data class Loaded(val items: List<YouTubeApi.Subscription>) : ChannelsState
}

/** Tiene la lista in memoria mentre si cambia scheda (niente database fino alla Fase 5). */
class ChannelsViewModel(app: Application) : AndroidViewModel(app) {
    var state by mutableStateOf<ChannelsState>(ChannelsState.Loading)
        private set
    private var loadedOnce = false

    fun loadIfNeeded() {
        if (!loadedOnce) refresh()
    }

    fun refresh() {
        loadedOnce = true
        state = ChannelsState.Loading
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val account = SettingsStore(ctx).googleAccount.first()
            if (account == null) {
                state = ChannelsState.NotSignedIn
                loadedOnce = false
                return@launch
            }
            state = try {
                val auth = GoogleAuth.authorize(ctx, account.email)
                val token = auth.accessToken
                if (auth.hasResolution() || token == null) {
                    ChannelsState.Error("Serve di nuovo l'accesso a Google: vai in Impostazioni ed esci e rientra.")
                } else {
                    ChannelsState.Loaded(YouTubeApi.mySubscriptions(token))
                }
            } catch (e: YouTubeException) {
                ChannelsState.Error(e.message ?: "Errore YouTube.")
            } catch (e: java.io.IOException) {
                ChannelsState.Error("Nessuna connessione: controlla la rete e riprova.")
            } catch (e: Exception) {
                ChannelsState.Error(GoogleAuth.describe(e))
            }
        }
    }
}

@Composable
fun ChannelsScreen(vm: ChannelsViewModel = viewModel()) {
    LaunchedEffect(Unit) { vm.loadIfNeeded() }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Canali", style = MaterialTheme.typography.headlineMedium)
                (vm.state as? ChannelsState.Loaded)?.let {
                    Text("${it.items.size} iscrizioni", style = MaterialTheme.typography.bodyMedium)
                }
            }
            IconButton(onClick = vm::refresh, enabled = vm.state != ChannelsState.Loading) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Ricarica")
            }
        }
        when (val s = vm.state) {
            ChannelsState.Loading -> Centered { CircularProgressIndicator() }
            ChannelsState.NotSignedIn -> Centered {
                Text("Accedi con Google dalla scheda Impostazioni per vedere le tue iscrizioni.", textAlign = TextAlign.Center)
            }
            is ChannelsState.Error -> Centered {
                Text(s.message, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(16.dp))
                Button(onClick = vm::refresh) { Text("Riprova") }
            }
            is ChannelsState.Loaded -> if (s.items.isEmpty()) {
                Centered { Text("Nessuna iscrizione trovata su questo account.", textAlign = TextAlign.Center) }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(s.items, key = { it.channelId }) { sub ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AsyncImage(
                                model = sub.avatarUrl,
                                contentDescription = null,
                                modifier = Modifier.size(44.dp).clip(CircleShape),
                            )
                            Spacer(Modifier.width(16.dp))
                            Text(sub.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { content() }
    }
}
