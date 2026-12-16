package io.github.surrejeje2020.iscrizioni.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** L'account Google collegato (non è un segreto: i token li tiene Android). */
data class GoogleAccount(val email: String?, val channelTitle: String?)

/** Impostazioni non segrete. */
class SettingsStore(context: Context) {
    private val store = context.applicationContext.settingsStore

    private val connected = stringPreferencesKey("google_connected")
    private val email = stringPreferencesKey("google_email")
    private val channel = stringPreferencesKey("google_channel_title")

    val googleAccount: Flow<GoogleAccount?> = store.data.map { p ->
        if (p[connected] == "true") GoogleAccount(p[email], p[channel]) else null
    }

    suspend fun setGoogleAccount(account: GoogleAccount?) {
        store.edit { p ->
            if (account == null) {
                p.remove(connected); p.remove(email); p.remove(channel)
            } else {
                p[connected] = "true"
                if (account.email != null) p[email] = account.email else p.remove(email)
                if (account.channelTitle != null) p[channel] = account.channelTitle else p.remove(channel)
            }
        }
    }
}
