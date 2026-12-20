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
    val channelsWithStats = db.channels().withStats()
    fun latestVideos(limit: Int, hideWatched: Boolean) =
        if (hideWatched) db.videos().latestUnwatched(limit) else db.videos().latest(limit)

    val unwatched = db.videos().unwatched()
    val unwatchedCount = db.videos().unwatchedCount()

    fun channel(id: String) = db.channels().byId(id)
    fun videosOfChannel(id: String) = db.videos().ofChannel(id)

    /**
     * Scarica gli ultimi 50 video lunghi di un canale (1 unità) e i dettagli di quelli nuovi (1 unità ogni 50).
     * Restituisce null se tutto va bene, altrimenti un messaggio d'errore.
     */
    suspend fun syncChannel(channelId: String, seenBefore: Long? = null): String? {
        val key = SecretStore(ctx).flow(ApiKey.YouTube).first() ?: return "Manca la chiave YouTube."
        return try {
            val refs = YouTubeApi.latestLongUploads(key, channelId, 50)
            refs.maxOfOrNull { it.publishedAt.toEpochMilli() }?.let { db.channels().bumpLastVideo(channelId, it) }
            val ids = refs.map { it.id }
            val known = db.videos().existing(ids).toSet()
            val details = ids.filter { it !in known }.chunked(50).flatMap { YouTubeApi.videos(key, it) }
            // I video vecchi scoperti qui, usciti prima dell'ultimo "segna tutto come visto",
            // non sono novità: entrano già visti, così non riempiono la scheda Novità.
            // Per un canale appena seguito (seenBefore) vale lo stesso per i video più vecchi di due settimane.
            val cutoff = listOfNotNull(settings.allSeenAt.first(), seenBefore).maxOrNull()
            db.videos().insertNew(details.map { v ->
                v.toEntity().let { e -> if (cutoff != null && e.publishedAt <= cutoff) e.copy(watched = true) else e }
            })
            null
        } catch (e: YouTubeException) {
            (e.message ?: "Errore YouTube.").also { ErrorLog.add("Pagina canale", it) }
        } catch (e: java.io.IOException) {
            ErrorLog.add("Pagina canale", "Rete: ${e.javaClass.simpleName} ${e.message.orEmpty()}")
            "Nessuna connessione: mostro i video salvati."
        }
    }

    suspend fun setWatched(videoId: String, watched: Boolean) = db.videos().setWatched(videoId, watched)

    val watchLater = db.videos().watchLater()

    // Gruppi di canali (build 33).
    val groups = db.groups().all()
    val groupMembers = db.groups().members()
    fun latestInGroup(groupId: Long, limit: Int, hideWatched: Boolean) = db.videos().latestInGroup(groupId, limit, hideWatched)
    suspend fun createGroup(name: String): Long = db.groups().insert(io.github.surrejeje2020.iscrizioni.db.ChannelGroupEntity(name = name.trim()))
    suspend fun deleteGroup(id: Long) = db.deleteGroup(id)
    suspend fun setInGroup(groupId: Long, channelId: String, inGroup: Boolean) {
        if (inGroup) db.groups().addMember(io.github.surrejeje2020.iscrizioni.db.GroupMemberEntity(groupId, channelId))
        else db.groups().removeMember(groupId, channelId)
    }
    suspend fun setWatchLater(videoId: String, on: Boolean) =
        db.videos().setWatchLater(videoId, if (on) System.currentTimeMillis() else null)

    suspend fun markWatched(ids: List<String>) = ids.chunked(500).forEach { db.videos().markWatched(it) }

    /** "Segna tutto come visto": i video indicati diventano visti e si ricorda il momento. */
    suspend fun markAllWatched(ids: List<String>) {
        ids.chunked(500).forEach { db.videos().markWatched(it) }
        settings.setAllSeenAt(System.currentTimeMillis())
    }

    val hideWatched = settings.hideWatched
    suspend fun setHideWatched(hide: Boolean) = settings.setHideWatched(hide)
    val lastSync = settings.lastSync

    /**
     * Sincronizza con YouTube. Se una sincronizzazione è già in corso, non ne parte un'altra.
     * L'elenco delle iscrizioni si rilegge al massimo una volta al giorno, salvo forceSubscriptions.
     */
    suspend fun sync(forceSubscriptions: Boolean = false, source: String = "Aggiornamento") {
        if (mutex.isLocked) return
        mutex.withLock {
            val key = SecretStore(ctx).flow(ApiKey.YouTube).first()
            val me = settings.myChannel.first()
            if (key == null || me == null) {
                _status.value = SyncStatus.Failed("In Impostazioni salva la chiave YouTube e il tuo canale.")
                ErrorLog.add(source, "Manca la chiave YouTube o il canale.")
                return
            }
            val before = QuotaTracker.sessionUnits
            _status.value = SyncStatus.Running("Leggo le iscrizioni…")
            try {
                syncWith(key, me.id, forceSubscriptions)
                settings.setLastSync(System.currentTimeMillis(), QuotaTracker.sessionUnits - before)
                _status.value = SyncStatus.Idle
            } catch (e: YouTubeException) {
                _status.value = SyncStatus.Failed(e.message ?: "Errore YouTube.")
                ErrorLog.add(source, e.message ?: "Errore YouTube.")
            } catch (e: java.io.IOException) {
                _status.value = SyncStatus.Failed("Nessuna connessione: mostro gli ultimi dati salvati.")
                ErrorLog.add(source, "Rete: ${e.javaClass.simpleName} ${e.message.orEmpty()}")
            } catch (e: Exception) {
                _status.value = SyncStatus.Failed(e.message ?: e.javaClass.simpleName)
                ErrorLog.add(source, "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
            }
        }
    }

    private suspend fun syncWith(key: String, myChannelId: String, forceSubscriptions: Boolean) = coroutineScope {
        val now = System.currentTimeMillis()
        val subsAge = settings.subscriptionsSyncedAt.first()?.let { now - it }
        var subs = db.channels().allNow()
        if (forceSubscriptions || subs.isEmpty() || subsAge == null || subsAge > SUBSCRIPTIONS_MAX_AGE_MS) {
            val fresh = YouTubeApi.subscriptions(key, myChannelId)
            db.replaceSubscriptions(fresh.map { ChannelEntity(it.channelId, it.title, it.avatarUrl) })
            settings.setSubscriptionsSyncedAt(now)
            subs = db.channels().allNow()
        }

        val gate = Semaphore(8)
        var done = 0
        val perChannel = subs.map { sub ->
            async {
                gate.withPermit {
                    YouTubeApi.latestLongUploads(key, sub.id).also {
                        done++
                        _status.value = SyncStatus.Running("Leggo i canali: $done di ${subs.size}")
                    }
                }.let { sub.id to it }
            }
        }.awaitAll()

        perChannel.forEach { (channelId, refs) ->
            refs.maxOfOrNull { it.publishedAt.toEpochMilli() }?.let { db.channels().bumpLastVideo(channelId, it) }
        }

        // Dettagli (videos.list) solo per i video recenti che il database non ha ancora.
        val candidates = perChannel.flatMap { it.second }.sortedByDescending { it.publishedAt }
            .distinctBy { it.id }.take(FEED_SIZE * 2).map { it.id }
        val known = candidates.chunked(500).flatMap { db.videos().existing(it) }.toSet()
        val missing = candidates.filter { it !in known }
        val details = missing.chunked(50).flatMap { YouTubeApi.videos(key, it) }
        db.videos().insertNew(details.map { it.toEntity() })
    }

    private fun YouTubeApi.Video.toEntity() = VideoEntity(
        id = id, channelId = channelId, channelTitle = channelTitle, title = title,
        publishedAt = publishedAt.toEpochMilli(), durationSeconds = durationSeconds, thumbnailUrl = thumbnailUrl,
    )

    companion object {
        const val FEED_SIZE = 50
        private const val SUBSCRIPTIONS_MAX_AGE_MS = 24L * 60 * 60 * 1000

        @Volatile private var instance: FeedRepository? = null
        fun get(context: Context): FeedRepository = instance ?: synchronized(this) {
            instance ?: FeedRepository(context).also { instance = it }
        }
    }
}
