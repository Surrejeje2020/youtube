package io.github.surrejeje2020.iscrizioni.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.content.ContextCompat
import io.github.surrejeje2020.iscrizioni.data.SettingsStore
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp


/** Le cinque schede della barra in basso. */
enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", TabIcons.Home),
    Novita("New", TabIcons.New),
    Canali("Channels", TabIcons.Channels),
    Suggerimenti("Discover", TabIcons.Discover),
    Impostazioni("Settings", TabIcons.Settings),
}

@Composable
fun AppRoot(requestedTab: Tab? = null, onTabConsumed: () -> Unit = {}, vm: FeedViewModel = viewModel()) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    LaunchedEffect(requestedTab) {
        if (requestedTab != null) {
            tab = requestedTab
            onTabConsumed()
        }
    }
    NotificationPermissionOnce()
    val unwatched by vm.repo.unwatchedCount.collectAsState(initial = 0)
    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = {
                            if (t == Tab.Novita && unwatched > 0) {
                                BadgedBox(badge = { Badge(containerColor = Yaru.Orange, contentColor = androidx.compose.ui.graphics.Color.White) { Text(if (unwatched > 99) "99+" else "$unwatched") } }) {
                                    Icon(t.icon, contentDescription = null)
                                }
                            } else {
                                Icon(t.icon, contentDescription = null)
                            }
                        },
                        label = { Text(t.label, maxLines = 1) },
                        // La scheda attiva: pillola arancione chiara e icona arancione, come nel mock-up.
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.tertiary,
                            selectedTextColor = MaterialTheme.colorScheme.tertiary,
                            indicatorColor = Yaru.Orange.copy(alpha = 0.20f),
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        // Ogni scheda tiene il suo stato (posizione nelle liste, filtri) anche quando si passa a un'altra.
        val tabStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
        Box(Modifier.fillMaxSize().padding(padding)) {
            tabStates.SaveableStateProvider(tab.name) {
            when (tab) {
                Tab.Impostazioni -> SettingsScreen()
                Tab.Canali -> ChannelsScreen()
                Tab.Home -> HomeScreen()
                Tab.Novita -> NovitaScreen()
                Tab.Suggerimenti -> SuggestionsScreen()
                else -> ComingSoon(tab)
            }
            }
        }
    }
}

/** Chiede una volta il permesso per le notifiche, che servono solo ai suggerimenti automatici. */
@Composable
private fun NotificationPermissionOnce() {
    val context = LocalContext.current
    val store = remember { SettingsStore(context) }
    val scope = rememberCoroutineScope()
    val asked by store.notificationsAsked.collectAsState(initial = true)
    val auto by store.autoSuggestions.collectAsState(initial = false)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(asked, auto) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (auto && !asked && !granted) {
            scope.launch { store.setNotificationsAsked() }
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
private fun ComingSoon(tab: Tab) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(tab.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(tab.label, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(4.dp))
        Text("Coming soon", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}
