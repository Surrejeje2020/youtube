package io.github.surrejeje2020.iscrizioni.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Dove si apre un video. */
enum class PlayerMode(val label: String) {
    YouTubeApp("YouTube app"),
    InApp("In the app"),
    ChromeTab("Chrome tab"),
}

/** Impostazioni non segrete. */
class SettingsStore(context: Context) {
    companion object {
        const val DEFAULT_SYNC_HOURS = 4
        const val DEFAULT_SUGGESTIONS_MODEL = "claude-opus-5-5"
    }

    private val store = context.applicationContext.settingsStore

    private val channelId = stringPreferencesKey("my_channel_id")
    private val channelTitle = stringPreferencesKey("my_channel_title")

    /** Il canale di cui leggere le iscrizioni (per esempio un account brand). */
    val myChannel: Flow<YouTubeApi.Channel?> = store.data.map { p ->
        p[channelId]?.let { YouTubeApi.Channel(it, p[channelTitle].orEmpty()) }
    }

    private val lastSyncAt = longPreferencesKey("last_sync_at")
    private val lastSyncUnits = intPreferencesKey("last_sync_units")

    /** Ultima sincronizzazione riuscita: quando e quante unità di quota ha usato. */
    data class LastSync(val at: Long, val units: Int)

    val lastSync: Flow<LastSync?> = store.data.map { p ->
        p[lastSyncAt]?.let { LastSync(it, p[lastSyncUnits] ?: 0) }
    }

    private val hideWatchedKey = androidx.datastore.preferences.core.booleanPreferencesKey("hide_watched")

    /** Nascondere nella Home i video già visti. */
    val hideWatched: Flow<Boolean> = store.data.map { it[hideWatchedKey] ?: false }

    suspend fun setHideWatched(hide: Boolean) {
        store.edit { it[hideWatchedKey] = hide }
    }

    private val subsSyncedAt = longPreferencesKey("subscriptions_synced_at")

    /** Quando è stato riletto l'elenco delle iscrizioni l'ultima volta. */
    val subscriptionsSyncedAt: Flow<Long?> = store.data.map { it[subsSyncedAt] }

    suspend fun setSubscriptionsSyncedAt(at: Long) {
        store.edit { it[subsSyncedAt] = at }
    }

    private val playerKey = stringPreferencesKey("player_mode")
    private val playerDefaultV22 = androidx.datastore.preferences.core.booleanPreferencesKey("player_default_v22")

    /** Esperimento Fase 8: dove si aprono i video. */
    val player: Flow<PlayerMode> = store.data.map { p ->
        // Fino alla build 21 la scelta salvata poteva essere un'altra: dalla build 22 il predefinito è
        // il player dentro l'app (scelta dell'utente a fine Fase 8), poi vale di nuovo quella dell'utente.
        if (p[playerDefaultV22] != true) PlayerMode.InApp
        else PlayerMode.entries.firstOrNull { it.name == p[playerKey] } ?: PlayerMode.InApp
    }

    suspend fun setPlayer(mode: PlayerMode) {
        store.edit { it[playerKey] = mode.name; it[playerDefaultV22] = true }
    }

    private val syncHoursKey = intPreferencesKey("sync_interval_hours")

    /** Ogni quante ore l'app si aggiorna da sola (0 = mai). */
    val syncIntervalHours: Flow<Int> = store.data.map { it[syncHoursKey] ?: DEFAULT_SYNC_HOURS }

    suspend fun setSyncIntervalHours(hours: Int) {
        store.edit { it[syncHoursKey] = hours }
    }

    private val bgAtKey = longPreferencesKey("bg_sync_at")
    private val bgResultKey = stringPreferencesKey("bg_sync_result")

    /** Ultimo aggiornamento automatico: quando e com'è andato (null se è andato bene). */
    data class BackgroundRun(val at: Long, val error: String?)

    val lastBackgroundRun: Flow<BackgroundRun?> = store.data.map { p ->
        p[bgAtKey]?.let { BackgroundRun(it, p[bgResultKey]?.takeIf { r -> r.isNotEmpty() }) }
    }

    suspend fun setLastBackgroundRun(at: Long, error: String?) {
        store.edit { p -> p[bgAtKey] = at; p[bgResultKey] = error.orEmpty() }
    }

    private val suggestionsModelKey = stringPreferencesKey("suggestions_model")

    /** Il modello Claude che genera i suggerimenti. */
    val suggestionsModel: Flow<String> = store.data.map { it[suggestionsModelKey] ?: DEFAULT_SUGGESTIONS_MODEL }

    suspend fun setSuggestionsModel(model: String) {
        store.edit { it[suggestionsModelKey] = model.trim().ifEmpty { DEFAULT_SUGGESTIONS_MODEL } }
    }

    // Notifiche dei nuovi video (build 42).
    private val notifyKey = androidx.datastore.preferences.core.booleanPreferencesKey("notify_new_videos")
    private val bellCheckKey = intPreferencesKey("bell_check_minutes")
    private val quietKey = androidx.datastore.preferences.core.booleanPreferencesKey("quiet_hours")

    /** Notifiche dei nuovi video dei canali con la campanella. */
    val notifyNewVideos: Flow<Boolean> = store.data.map { it[notifyKey] ?: true }
    suspend fun setNotifyNewVideos(on: Boolean) { store.edit { it[notifyKey] = on } }

    /** Ogni quanti minuti controllare solo i canali con la campanella (0 = solo col giro completo). */
    val bellCheckMinutes: Flow<Int> = store.data.map { it[bellCheckKey] ?: 30 }
    suspend fun setBellCheckMinutes(minutes: Int) { store.edit { it[bellCheckKey] = minutes } }

    /** Ore di silenzio 23–7: le notifiche aspettano il mattino. */
    val quietHours: Flow<Boolean> = store.data.map { it[quietKey] ?: true }
    suspend fun setQuietHours(on: Boolean) { store.edit { it[quietKey] = on } }

    private val autoSuggestionsKey = androidx.datastore.preferences.core.booleanPreferencesKey("auto_suggestions")

    /** Fase 12: generare i suggerimenti da soli una volta al mese. */
    val autoSuggestions: Flow<Boolean> = store.data.map { it[autoSuggestionsKey] ?: true }

    suspend fun setAutoSuggestions(on: Boolean) {
        store.edit { it[autoSuggestionsKey] = on }
    }

    private val notificationsAskedKey = androidx.datastore.preferences.core.booleanPreferencesKey("notifications_asked")
    val notificationsAsked: Flow<Boolean> = store.data.map { it[notificationsAskedKey] ?: false }

    suspend fun setNotificationsAsked() {
        store.edit { it[notificationsAskedKey] = true }
    }

    private val oauthClientIdKey = stringPreferencesKey("oauth_client_id")
    private val googleChannelIdKey = stringPreferencesKey("google_channel_id")
    private val googleChannelTitleKey = stringPreferencesKey("google_channel_title")

    /** ID client OAuth di Google Cloud (non è un segreto): serve all'accesso per iscriversi dall'app. */
    val oauthClientId: Flow<String?> = store.data.map { it[oauthClientIdKey] }

    suspend fun setOauthClientId(id: String) {
        store.edit { p -> id.trim().let { if (it.isEmpty()) p.remove(oauthClientIdKey) else p[oauthClientIdKey] = it } }
    }

    /** Il canale YouTube con cui l'utente ha fatto l'accesso (null se non collegato). */
    val googleChannel: Flow<YouTubeApi.Channel?> = store.data.map { p ->
        p[googleChannelIdKey]?.let { YouTubeApi.Channel(it, p[googleChannelTitleKey].orEmpty()) }
    }

    suspend fun setGoogleChannel(channel: YouTubeApi.Channel?) {
        store.edit { p ->
            if (channel == null) {
                p.remove(googleChannelIdKey); p.remove(googleChannelTitleKey)
            } else {
                p[googleChannelIdKey] = channel.id; p[googleChannelTitleKey] = channel.title
            }
        }
    }

    private val allSeenAtKey = longPreferencesKey("all_seen_at")

    /** L'ultima volta che l'utente ha toccato "segna tutto come visto" in Novità. */
    val allSeenAt: Flow<Long?> = store.data.map { it[allSeenAtKey] }

    suspend fun setAllSeenAt(at: Long) {
        store.edit { it[allSeenAtKey] = at }
    }

    suspend fun setLastSync(at: Long, units: Int) {
        store.edit { p -> p[lastSyncAt] = at; p[lastSyncUnits] = units }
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
