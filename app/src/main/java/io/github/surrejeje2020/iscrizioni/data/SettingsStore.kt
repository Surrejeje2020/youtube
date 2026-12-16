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

/** Impostazioni non segrete. */
class SettingsStore(context: Context) {
    private val store = context.applicationContext.settingsStore

    private val channelId = stringPreferencesKey("my_channel_id")
    private val channelTitle = stringPreferencesKey("my_channel_title")

    /** Il canale di cui leggere le iscrizioni (per esempio un account brand). */
    val myChannel: Flow<YouTubeApi.Channel?> = store.data.map { p ->
        p[channelId]?.let { YouTubeApi.Channel(it, p[channelTitle].orEmpty()) }
    }

    suspend fun setMyChannel(channel: YouTubeApi.Channel?) {
        store.edit { p ->
            if (channel == null) {
                p.remove(channelId); p.remove(channelTitle)
            } else {
                p[channelId] = channel.id
                p[channelTitle] = channel.title
            }
        }
    }
}
