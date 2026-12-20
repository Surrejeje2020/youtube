package io.github.surrejeje2020.iscrizioni.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.ZoneId

private val Context.quotaStore: DataStore<Preferences> by preferencesDataStore(name = "quota")

/**
 * Stima delle unità di quota YouTube usate oggi. La quota si azzera a mezzanotte, ora del Pacifico.
 * Ogni chiamata che l'app fa (list di channels, subscriptions, playlistItems, videos) costa 1 unità.
 */
object QuotaTracker {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val dayKey = stringPreferencesKey("day")
    private val usedKey = intPreferencesKey("used")
    private var store: DataStore<Preferences>? = null

    /** Contatore in memoria delle unità usate dall'avvio: serve a misurare un singolo caricamento. */
    @Volatile var sessionUnits = 0
        private set

    fun init(context: Context) {
        if (store == null) store = context.applicationContext.quotaStore
    }

    private fun today() = LocalDate.now(zone).toString()

    val usedToday: Flow<Int>
        get() = store!!.data.map { p -> if (p[dayKey] == today()) p[usedKey] ?: 0 else 0 }

    suspend fun add(units: Int) {
        synchronized(this) { sessionUnits += units }
        store?.edit { p ->
            val day = today()
            val current = if (p[dayKey] == day) p[usedKey] ?: 0 else 0
            p[dayKey] = day
            p[usedKey] = current + units
        }
    }
}
