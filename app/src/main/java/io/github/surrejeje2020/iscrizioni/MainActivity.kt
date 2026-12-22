package io.github.surrejeje2020.iscrizioni

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import io.github.surrejeje2020.iscrizioni.data.AutoSuggestions
import io.github.surrejeje2020.iscrizioni.data.BackgroundSync
import io.github.surrejeje2020.iscrizioni.ui.AppRoot
import io.github.surrejeje2020.iscrizioni.ui.AppTheme
import io.github.surrejeje2020.iscrizioni.ui.Tab

class MainActivity : ComponentActivity() {
    /** Scheda da aprire quando si arriva da una notifica. */
    private val requestedTab = mutableStateOf<Tab?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BackgroundSync.ensureScheduled(this)
        io.github.surrejeje2020.iscrizioni.data.NewVideoNotifier.ensureScheduled(this)
        AutoSuggestions.ensureScheduled(this)
        readTab(intent)
        enableEdgeToEdge()
        setContent { AppTheme { AppRoot(requestedTab = requestedTab.value, onTabConsumed = { requestedTab.value = null }) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readTab(intent)
    }

    private fun readTab(intent: Intent?) {
        val name = intent?.getStringExtra(AutoSuggestions.EXTRA_OPEN_TAB) ?: return
        requestedTab.value = Tab.entries.firstOrNull { it.name == name }
        intent.removeExtra(AutoSuggestions.EXTRA_OPEN_TAB)
    }
}
