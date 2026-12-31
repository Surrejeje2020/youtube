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
import kotlinx.coroutines.launch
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
     * Scarica gli ultimi 50 video lunghi e live di un canale (2 unità) e i dettagli di quelli nuovi (1 unità ogni 50).
     * Restituisce null se tutto va bene, altrimenti un messaggio d'errore.
     */
    suspend fun syncChannel(channelId: String, seenBefore: Long? = null): String? {
        val key = SecretStore(ctx).flow(ApiKey.YouTube).first() ?: return "YouTube key missing."
        return try {
            val member = db.channels().byIdNow(channelId)?.member == true
            val refs = YouTubeApi.latestLongUploadsAndLives(key, channelId, 50, member)
            refs.maxOfOrNull { it.publishedAt.toEpochMilli() }?.let { db.channels().bumpLastVideo(channelId, it) }
            val ids = refs.map { it.id }
            val known = db.videos().existing(ids).toSet()
            val details = ids.filter { it !in known }.chunked(50).flatMap { YouTubeApi.videos(key, it) }
            // I video vecchi scoperti qui, usciti prima dell'ultimo "segna tutto come visto",
            // non sono novità: entrano già visti, così non riempiono la scheda Novità.
            // Per un canale appena seguito (seenBefore) vale lo stesso per i video più vecchi di due settimane.
            val cutoff = listOfNotNull(settings.allSeenAt.first(), seenBefore).maxOrNull()
            db.videos().insertNew(details.toEntities(refs).map { e ->
                if (cutoff != null && e.publishedAt <= cutoff) e.copy(watched = true) else e
            })
            null
        } catch (e: YouTubeException) {
            (e.message ?: "YouTube error.").also { ErrorLog.add("Channel page", it) }
        } catch (e: java.io.IOException) {
            ErrorLog.add("Channel page", "Network: ${e.javaClass.simpleName} ${e.message.orEmpty()}")
            "No connection: showing saved videos."
        }
    }

    suspend fun setWatched(videoId: String, watched: Boolean) = db.videos().setWatched(videoId, watched)

    val watchLater = db.videos().watchLater()

    // History e Watched (build 39).
    val history = db.videos().history()
    val finished = db.videos().finished()
    private val background = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    suspend fun setOpened(videoId: String) = db.videos().setOpened(videoId, System.currentTimeMillis())
    suspend fun setFinished(videoId: String) = db.videos().setFinished(videoId, System.currentTimeMillis())
    suspend fun reset(videoId: String) = db.videos().reset(videoId)
    suspend fun removeFromHistory(videoId: String) = db.videos().removeFromHistory(videoId)
    suspend fun clearHistory() = db.videos().clearHistory()

    // Campanella e notifiche (build 42).
    val bellCount = db.channels().bellCount()
    suspend fun setBell(channelId: String, on: Boolean) =
        db.channels().setBell(channelId, on, if (on) System.currentTimeMillis() else null)
    suspend fun toNotify() = db.videos().toNotify()
    suspend fun markNotified(ids: List<String>) = db.videos().markNotified(ids, System.currentTimeMillis())
    suspend fun latestNow(): VideoEntity? = db.videos().latest(1).first().firstOrNull()

    /** Per notifiche e ricevitori: lavora fuori dalla schermata, anche se questa si chiude. */
    fun inBackground(block: suspend FeedRepository.() -> Unit) {
        background.launch { block() }
    }

    /**
     * Controllo rapido dei soli canali con la campanella (2 unità per canale più i dettagli dei video nuovi).
     * Se è in corso l'aggiornamento completo non fa nulla: quello copre già tutti i canali.
     */
    suspend fun syncBellChannels() {
        if (!mutex.tryLock()) return
        try {
            val key = SecretStore(ctx).flow(ApiKey.YouTube).first() ?: return
            val bells = db.channels().bellChannels()
            if (bells.isEmpty()) return
            val refs = bells.flatMap { ch ->
                runCatching { YouTubeApi.latestLongUploadsAndLives(key, ch.id, 5, ch.member) }.getOrElse {
                    ErrorLog.add("Bell check", it.message ?: it.javaClass.simpleName); emptyList()
                }.also { r -> r.maxOfOrNull { it.publishedAt.toEpochMilli() }?.let { db.channels().bumpLastVideo(ch.id, it) } }
            }
            val ids = refs.map { it.id }.distinct()
            val known = db.videos().existing(ids).toSet()
            val details = ids.filter { it !in known }.chunked(50).flatMap { YouTubeApi.videos(key, it) }
            db.videos().insertNew(details.toEntities(refs))
        } catch (e: Exception) {
            ErrorLog.add("Bell check", "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
        } finally {
            mutex.unlock()
        }
    }

    // "Not interested" e statistiche (build 41).
    suspend fun hide(videoId: String) = db.videos().hide(videoId, System.currentTimeMillis())
    suspend fun unhideAll() = db.videos().unhideAll()
    val hiddenCount = db.videos().hiddenCount()
    suspend fun activity() = db.videos().activity()
    suspend fun publishedSince(since: Long) = db.videos().publishedSince(since)
    suspend fun channelsNow() = db.channels().allNow()

    /**
     * Il player dell'app comunica dove si è arrivati. Si salva anche se l'Activity si chiude subito dopo.
     * Oltre il 90% (o a fine video) il video conta come finito e passa in Watched.
     */
    fun savePosition(videoId: String, seconds: Long, duration: Long, ended: Boolean) {
        background.launch {
            val v = db.videos().byId(videoId) ?: return@launch
            if (v.finishedAt != null) return@launch
            if (ended || (duration > 0 && seconds >= duration * 9 / 10)) {
                db.videos().setPosition(videoId, 0)
                db.videos().setFinished(videoId, System.currentTimeMillis())
            } else if (seconds > 0) {
                db.videos().setPosition(videoId, seconds)
            }
        }
    }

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

    /** "Mark all as watched": i video indicati diventano visti e si ricorda il momento. */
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
    suspend fun sync(forceSubscriptions: Boolean = false, source: String = "Refresh") {
        if (mutex.isLocked) return
        mutex.withLock {
            val key = SecretStore(ctx).flow(ApiKey.YouTube).first()
            val me = settings.myChannel.first()
            if (key == null || me == null) {
                _status.value = SyncStatus.Failed("In Settings, save your YouTube key and your channel.")
                ErrorLog.add(source, "YouTube key or channel missing.")
                return
            }
            val before = QuotaTracker.sessionUnits
            _status.value = SyncStatus.Running("Reading subscriptions…")
            try {
                syncWith(key, me.id, forceSubscriptions)
                settings.setLastSync(System.currentTimeMillis(), QuotaTracker.sessionUnits - before)
                _status.value = SyncStatus.Idle
            } catch (e: YouTubeException) {
                _status.value = SyncStatus.Failed(e.message ?: "YouTube error.")
                ErrorLog.add(source, e.message ?: "YouTube error.")
            } catch (e: java.io.IOException) {
                _status.value = SyncStatus.Failed("No connection: showing the last saved data.")
                ErrorLog.add(source, "Network: ${e.javaClass.simpleName} ${e.message.orEmpty()}")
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
                    YouTubeApi.latestLongUploadsAndLives(key, sub.id, member = sub.member).also {
                        done++
                        _status.value = SyncStatus.Running("Reading channels: $done of ${subs.size}")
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
        db.videos().insertNew(details.toEntities(perChannel.flatMap { it.second }))
    }

    /**
     * Dettagli -> righe del database. I video della playlist dei membri (UUMO) sono segnati "membersOnly";
     * quella playlist contiene anche gli Shorts per membri, quindi lì si scartano i video fino a 3 minuti.
     */
    private fun List<YouTubeApi.Video>.toEntities(refs: List<YouTubeApi.VideoRef>): List<VideoEntity> {
        val members = refs.filter { it.membersOnly }.map { it.id }.toSet()
        return mapNotNull { v ->
            val m = v.id in members
            if (m && v.durationSeconds in 1..180) null else v.toEntity().copy(membersOnly = m)
        }
    }

    /** Membro di un canale: accendendolo, legge subito anche i video per membri di quel canale. */
    suspend fun setMember(channelId: String, on: Boolean): String? {
        db.channels().setMember(channelId, on)
        return if (on) syncChannel(channelId) else null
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
