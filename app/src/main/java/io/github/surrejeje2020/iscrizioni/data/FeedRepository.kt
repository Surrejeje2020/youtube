package io.github.surrejeje2020.iscrizioni.data

import android.content.Context
import io.github.surrejeje2020.iscrizioni.db.AppDatabase
import io.github.surrejeje2020.iscrizioni.db.ChannelEntity
import io.github.surrejeje2020.iscrizioni.db.VideoEntity
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/** Stato della sincronizzazione, condiviso da Home e Canali. */
sealed interface SyncStatus {
    data object Idle : SyncStatus
    data class Running(val progress: String) : SyncStatus
    data class Failed(val message: String) : SyncStatus
}

/**
 * Unica fonte dei dati per le schermate: il database sul telefono.
 * sync() legge da YouTube e aggiorna il database; le schermate si aggiornano da sole.
 */
class FeedRepository private constructor(context: Context) {
    private val ctx = context.applicationContext
    private val db = AppDatabase.get(ctx)
    private val settings = SettingsStore(ctx)
    private val mutex = Mutex()

    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val status: StateFlow<SyncStatus> = _status

    val channels = db.channels().all()
    fun latestVideos(limit: Int) = db.videos().latest(limit)
    val lastSync = settings.lastSync

    /** Sincronizza con YouTube. Se una sincronizzazione è già in corso, non ne parte un'altra. */
    suspend fun sync() {
        if (mutex.isLocked) return
        mutex.withLock {
            val key = SecretStore(ctx).flow(ApiKey.YouTube).first()
            val me = settings.myChannel.first()
            if (key == null || me == null) {
                _status.value = SyncStatus.Failed("In Impostazioni salva la chiave YouTube e il tuo canale.")
                return
            }
            val before = QuotaTracker.sessionUnits
            _status.value = SyncStatus.Running("Leggo le iscrizioni…")
            try {
                syncWith(key, me.id)
                settings.setLastSync(System.currentTimeMillis(), QuotaTracker.sessionUnits - before)
                _status.value = SyncStatus.Idle
            } catch (e: YouTubeException) {
                _status.value = SyncStatus.Failed(e.message ?: "Errore YouTube.")
            } catch (e: java.io.IOException) {
                _status.value = SyncStatus.Failed("Nessuna connessione: mostro gli ultimi dati salvati.")
            } catch (e: Exception) {
                _status.value = SyncStatus.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private suspend fun syncWith(key: String, myChannelId: String) = coroutineScope {
        val subs = YouTubeApi.subscriptions(key, myChannelId)
        db.replaceSubscriptions(subs.map { ChannelEntity(it.channelId, it.title, it.avatarUrl) })

        val gate = Semaphore(8)
        var done = 0
        val perChannel = subs.map { sub ->
            async {
                gate.withPermit {
                    YouTubeApi.latestLongUploads(key, sub.channelId).also {
                        done++
                        _status.value = SyncStatus.Running("Leggo i canali: $done di ${subs.size}")
                    }
                }.let { sub.channelId to it }
            }
        }.awaitAll()

        perChannel.forEach { (channelId, refs) ->
            refs.maxOfOrNull { it.publishedAt.toEpochMilli() }?.let { db.channels().bumpLastVideo(channelId, it) }
        }

        val newest = perChannel.flatMap { it.second }.sortedByDescending { it.publishedAt }
            .distinctBy { it.id }.take(FEED_SIZE)
        val details = newest.map { it.id }.chunked(50).flatMap { YouTubeApi.videos(key, it) }
        db.videos().upsert(details.map {
            VideoEntity(
                id = it.id, channelId = it.channelId, channelTitle = it.channelTitle, title = it.title,
                publishedAt = it.publishedAt.toEpochMilli(), durationSeconds = it.durationSeconds,
                thumbnailUrl = it.thumbnailUrl,
            )
        })
    }

    companion object {
        const val FEED_SIZE = 50

        @Volatile private var instance: FeedRepository? = null
        fun get(context: Context): FeedRepository = instance ?: synchronized(this) {
            instance ?: FeedRepository(context).also { instance = it }
        }
    }
}
