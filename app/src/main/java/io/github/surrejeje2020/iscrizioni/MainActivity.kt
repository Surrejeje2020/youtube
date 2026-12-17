package io.github.surrejeje2020.iscrizioni

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.surrejeje2020.iscrizioni.ui.AppRoot
import io.github.surrejeje2020.iscrizioni.ui.AppTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        io.github.surrejeje2020.iscrizioni.data.QuotaTracker.init(this)
        io.github.surrejeje2020.iscrizioni.data.BackgroundSync.ensureScheduled(this)
        enableEdgeToEdge()
        setContent { AppTheme { AppRoot() } }
    }
}
