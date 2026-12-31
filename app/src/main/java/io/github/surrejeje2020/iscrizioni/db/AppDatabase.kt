package io.github.surrejeje2020.iscrizioni.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Un canale seguito. lastVideoAt: data dell'ultimo video lungo visto dall'app (millisecondi). */
@Entity(tableName = "channels")
data class ChannelEntity(
    @PrimaryKey val id: String,
    val title: String,
    val avatarUrl: String?,
    val lastVideoAt: Long? = null,
    /** Campanella (build 42): notifica i nuovi video di questo canale. */
    val bell: Boolean = false,
    /** Da quando la campanella è accesa: si notificano solo i video usciti dopo. */
    val bellSince: Long? = null,
    /** Membro a pagamento del canale (build 44): si leggono anche i video solo per membri. */
    val member: Boolean = false,
)

/** Un video lungo di un canale seguito. */
@Entity(tableName = "videos", indices = [Index("channelId"), Index("publishedAt")])
data class VideoEntity(
    @PrimaryKey val id: String,
    val channelId: String,
    val channelTitle: String,
    val title: String,
    val publishedAt: Long,
    val durationSeconds: Long,
    val thumbnailUrl: String?,
    /** Segnato come visto: automaticamente quando lo si apre dall'app, o a mano col tocco prolungato. */
    val watched: Boolean = false,
    /** Quando è stato messo in "Watch later"; null se non c'è. Esce dalla lista quando lo si apre. */
    val watchLaterAt: Long? = null,
    /** Ultima apertura dall'app (build 39): con finishedAt null il video sta in History. */
    val openedAt: Long? = null,
    /** Dove ci si è fermati nel player dell'app, in secondi. */
    val positionSeconds: Long = 0,
    /** Quando è stato finito (oltre il 90% o segnato a mano): il video sta in Watched. */
    val finishedAt: Long? = null,
    /** "Not interested" (build 41): il video sparisce da tutte le liste. */
    val hiddenAt: Long? = null,
    /** Quando è stata mostrata la notifica di questo video (build 42). */
    val notifiedAt: Long? = null,
    /** Video solo per membri (build 44): si apre nell'app YouTube, dove c'è l'abbonamento. */
    val membersOnly: Boolean = false,
) {
    /** Iniziato e non finito, con un punto da cui riprendere. */
    val inProgress get() = openedAt != null && finishedAt == null && positionSeconds > 0
}

/** Numero di video di un canale (statistiche). */
data class ChannelCount(val channelId: String, val count: Int)

/** Una generazione di suggerimenti: quando, con quale modello, quanto è costata e cosa ha risposto Claude. */
@Entity(tableName = "suggestion_runs")
data class SuggestionRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val model: String,
    val inputTokens: Int,
    val outputTokens: Int,
    /** Costo stimato in dollari; null se il modello non è nella tabella dei prezzi. */
    val costUsd: Double?,
    /** Il JSON restituito da Claude ({"suggestions": [...]}), oppure null se c'è stato un errore. */
    val resultJson: String?,
    val error: String?,
    /** Esito della verifica su YouTube (Fase 11); null se la generazione non è ancora stata verificata. */
    val verifyNote: String? = null,
    /** Generata da sola (Fase 12) invece che col pulsante. */
    val automatic: Boolean = false,
)

/** Un canale proposto e trovato davvero su YouTube: una scheda nella schermata Suggerimenti. */
@Entity(tableName = "suggestion_cards", indices = [Index("runId")])
data class SuggestionCardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val runId: Long,
    val channelId: String,
    val title: String,
    val avatarUrl: String?,
    val subscribers: Long?,
    val reason: String,
    val kind: String,
    /** Titoli degli ultimi video lunghi, uno per riga. */
    val recentTitles: String,
)

/** Un canale scartato: non torna nelle generazioni successive. */
@Entity(tableName = "discarded_channels")
data class DiscardedChannelEntity(
    @PrimaryKey val channelId: String,
    val title: String,
    val discardedAt: Long,
)

/** Un gruppo di canali creato dall'utente (resta sul telefono). */
@Entity(tableName = "channel_groups")
data class ChannelGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
)

/** Un canale dentro un gruppo. Un canale può stare in più gruppi. */
@Entity(tableName = "channel_group_members", primaryKeys = ["groupId", "channelId"], indices = [Index("channelId")])
data class GroupMemberEntity(
    val groupId: Long,
    val channelId: String,
)

@Dao
interface GroupDao {
    @Query("SELECT * FROM channel_groups ORDER BY name COLLATE NOCASE")
    fun all(): Flow<List<ChannelGroupEntity>>

    @Query("SELECT * FROM channel_group_members")
    fun members(): Flow<List<GroupMemberEntity>>

    @Insert
    suspend fun insert(group: ChannelGroupEntity): Long

    @Query("DELETE FROM channel_groups WHERE id = :id")
    suspend fun deleteGroup(id: Long)

    @Query("DELETE FROM channel_group_members WHERE groupId = :id")
    suspend fun deleteMembersOf(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addMember(member: GroupMemberEntity)

    @Query("DELETE FROM channel_group_members WHERE groupId = :groupId AND channelId = :channelId")
    suspend fun removeMember(groupId: Long, channelId: String)
}

/** Titolo di un video con il suo canale: serve al prompt dei suggerimenti. */
data class ChannelTitle(val channelId: String, val title: String)

@Dao
interface SuggestionDao {
    @Query("SELECT * FROM suggestion_runs ORDER BY createdAt DESC")
    fun all(): Flow<List<SuggestionRunEntity>>

    @Insert
    suspend fun insert(run: SuggestionRunEntity): Long

    @Query("UPDATE suggestion_runs SET verifyNote = :note WHERE id = :id")
    suspend fun setVerifyNote(id: Long, note: String)

    @Query("SELECT * FROM suggestion_runs ORDER BY createdAt DESC")
    suspend fun allNow(): List<SuggestionRunEntity>

    @Query("SELECT COUNT(*) FROM suggestion_cards WHERE runId = :runId AND channelId NOT IN (SELECT channelId FROM discarded_channels) AND channelId NOT IN (SELECT id FROM channels)")
    suspend fun visibleCardCount(runId: Long): Int

    @Query("SELECT * FROM suggestion_runs WHERE id = :id")
    suspend fun run(id: Long): SuggestionRunEntity?

    /** Le schede di una generazione, senza i canali scartati o ormai seguiti. */
    @Query(
        """
        SELECT * FROM suggestion_cards WHERE runId = :runId
          AND channelId NOT IN (SELECT channelId FROM discarded_channels)
          AND channelId NOT IN (SELECT id FROM channels)
        ORDER BY id
        """
    )
    fun cards(runId: Long): Flow<List<SuggestionCardEntity>>

    @Insert
    suspend fun insertCards(cards: List<SuggestionCardEntity>)

    @Query("SELECT * FROM discarded_channels ORDER BY discardedAt DESC")
    fun discarded(): Flow<List<DiscardedChannelEntity>>

    @Query("SELECT * FROM discarded_channels")
    suspend fun discardedNow(): List<DiscardedChannelEntity>

    @Query("SELECT channelId FROM discarded_channels")
    suspend fun discardedIds(): List<String>

    @Upsert
    suspend fun discard(channel: DiscardedChannelEntity)

    @Query("DELETE FROM discarded_channels WHERE channelId = :channelId")
    suspend fun restore(channelId: String)
}

/** Un canale con il numero dei suoi video salvati e non ancora visti. */
data class ChannelWithStats(
    @Embedded val channel: ChannelEntity,
    val unwatched: Int,
)

@Dao
interface ChannelDao {
    @Query(
        """
        SELECT c.*, (SELECT COUNT(*) FROM videos v WHERE v.channelId = c.id AND v.watched = 0 AND v.hiddenAt IS NULL) AS unwatched
        FROM channels c
        ORDER BY c.lastVideoAt IS NULL, c.lastVideoAt DESC, c.title COLLATE NOCASE
        """
    )
    fun withStats(): Flow<List<ChannelWithStats>>

    @Query("SELECT * FROM channels ORDER BY title COLLATE NOCASE")
    fun all(): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels")
    suspend fun allNow(): List<ChannelEntity>

    @Query("SELECT * FROM channels WHERE id = :id")
    fun byId(id: String): Flow<ChannelEntity?>

    @Upsert
    suspend fun upsert(channels: List<ChannelEntity>)

    @Query("DELETE FROM channels WHERE id NOT IN (:keep)")
    suspend fun deleteOthers(keep: List<String>)

    @Query("DELETE FROM channels WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE channels SET bell = :on, bellSince = :since WHERE id = :id")
    suspend fun setBell(id: String, on: Boolean, since: Long?)

    @Query("UPDATE channels SET member = :on WHERE id = :id")
    suspend fun setMember(id: String, on: Boolean)

    @Query("SELECT * FROM channels WHERE id = :id")
    suspend fun byIdNow(id: String): ChannelEntity?

    @Query("SELECT * FROM channels WHERE bell = 1")
    suspend fun bellChannels(): List<ChannelEntity>

    @Query("SELECT COUNT(*) FROM channels WHERE bell = 1")
    fun bellCount(): Flow<Int>

    @Query("UPDATE channels SET lastVideoAt = :at WHERE id = :id AND (lastVideoAt IS NULL OR lastVideoAt < :at)")
    suspend fun bumpLastVideo(id: String, at: Long)
}

@Dao
interface VideoDao {
    @Query("SELECT * FROM videos WHERE hiddenAt IS NULL ORDER BY publishedAt DESC LIMIT :limit")
    fun latest(limit: Int): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos WHERE channelId = :channelId AND hiddenAt IS NULL ORDER BY publishedAt DESC")
    fun ofChannel(channelId: String): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos WHERE watched = 0 AND hiddenAt IS NULL ORDER BY publishedAt DESC LIMIT :limit")
    fun latestUnwatched(limit: Int): Flow<List<VideoEntity>>

    @Query("SELECT channelId, title FROM videos ORDER BY publishedAt DESC")
    suspend fun titlesNewestFirst(): List<ChannelTitle>

    /** Tutti i video non visti, dal più recente: la scheda Novità. */
    @Query("SELECT * FROM videos WHERE watched = 0 AND hiddenAt IS NULL ORDER BY publishedAt DESC")
    fun unwatched(): Flow<List<VideoEntity>>

    @Query("SELECT COUNT(*) FROM videos WHERE watched = 0 AND hiddenAt IS NULL")
    fun unwatchedCount(): Flow<Int>

    /** Gli ultimi video dei canali di un gruppo (Home con un gruppo scelto). */
    @Query(
        """
        SELECT * FROM videos
        WHERE channelId IN (SELECT channelId FROM channel_group_members WHERE groupId = :groupId)
          AND (:hideWatched = 0 OR watched = 0) AND hiddenAt IS NULL
        ORDER BY publishedAt DESC LIMIT :limit
        """
    )
    fun latestInGroup(groupId: Long, limit: Int, hideWatched: Boolean): Flow<List<VideoEntity>>

    /** History: video aperti e non finiti, dall'ultimo aperto. */
    @Query("SELECT * FROM videos WHERE openedAt IS NOT NULL AND finishedAt IS NULL AND hiddenAt IS NULL ORDER BY openedAt DESC")
    fun history(): Flow<List<VideoEntity>>

    /** Watched: video finiti, dall'ultimo finito. */
    @Query("SELECT * FROM videos WHERE finishedAt IS NOT NULL ORDER BY finishedAt DESC LIMIT 300")
    fun finished(): Flow<List<VideoEntity>>

    /** Aperto adesso: esce da New ed entra in History. */
    @Query("UPDATE videos SET watched = 1, openedAt = :at, watchLaterAt = NULL WHERE id = :id")
    suspend fun setOpened(id: String, at: Long)

    @Query("UPDATE videos SET positionSeconds = :seconds WHERE id = :id")
    suspend fun setPosition(id: String, seconds: Long)

    @Query("UPDATE videos SET watched = 1, finishedAt = :at, watchLaterAt = NULL WHERE id = :id")
    suspend fun setFinished(id: String, at: Long)

    /** "Mark as unwatched": torna nuovo, fuori da History e Watched. */
    @Query("UPDATE videos SET watched = 0, openedAt = NULL, finishedAt = NULL, positionSeconds = 0 WHERE id = :id")
    suspend fun reset(id: String)

    @Query("UPDATE videos SET openedAt = NULL, positionSeconds = 0 WHERE id = :id")
    suspend fun removeFromHistory(id: String)

    @Query("UPDATE videos SET openedAt = NULL, positionSeconds = 0 WHERE openedAt IS NOT NULL AND finishedAt IS NULL")
    suspend fun clearHistory()

    /** "Not interested": esce da New, Watch later e History; si può ripristinare da Settings. */
    @Query("UPDATE videos SET hiddenAt = :at, watched = 1, watchLaterAt = NULL WHERE id = :id")
    suspend fun hide(id: String, at: Long)

    @Query("UPDATE videos SET hiddenAt = NULL WHERE hiddenAt IS NOT NULL")
    suspend fun unhideAll()

    @Query("SELECT COUNT(*) FROM videos WHERE hiddenAt IS NOT NULL")
    fun hiddenCount(): Flow<Int>

    /** Per le statistiche: tutto ciò che è stato aperto o finito. */
    @Query("SELECT * FROM videos WHERE openedAt IS NOT NULL OR finishedAt IS NOT NULL")
    suspend fun activity(): List<VideoEntity>

    /** Per le statistiche: quanti video ha pubblicato ogni canale da una certa data. */
    @Query("SELECT channelId, COUNT(*) AS count FROM videos WHERE publishedAt > :since GROUP BY channelId")
    suspend fun publishedSince(since: Long): List<ChannelCount>

    /** Nuovi video dei canali con la campanella, non ancora notificati né visti. */
    @Query(
        """
        SELECT v.* FROM videos v JOIN channels c ON c.id = v.channelId
        WHERE c.bell = 1 AND v.notifiedAt IS NULL AND v.watched = 0 AND v.hiddenAt IS NULL
          AND v.publishedAt > IFNULL(c.bellSince, 0)
        ORDER BY v.publishedAt DESC LIMIT 20
        """
    )
    suspend fun toNotify(): List<VideoEntity>

    @Query("UPDATE videos SET notifiedAt = :at WHERE id IN (:ids)")
    suspend fun markNotified(ids: List<String>, at: Long)

    @Query("SELECT * FROM videos WHERE id = :id")
    suspend fun byId(id: String): VideoEntity?

    /** La lista "Watch later", dall'ultimo aggiunto. */
    @Query("SELECT * FROM videos WHERE watchLaterAt IS NOT NULL AND hiddenAt IS NULL ORDER BY watchLaterAt DESC")
    fun watchLater(): Flow<List<VideoEntity>>

    @Query("UPDATE videos SET watchLaterAt = :at WHERE id = :id")
    suspend fun setWatchLater(id: String, at: Long?)

    @Query("UPDATE videos SET watched = :watched WHERE id = :id")
    suspend fun setWatched(id: String, watched: Boolean)

    @Query("UPDATE videos SET watched = 1 WHERE id IN (:ids)")
    suspend fun markWatched(ids: List<String>)

    @Query("SELECT id FROM videos WHERE id IN (:ids)")
    suspend fun existing(ids: List<String>): List<String>

    /** Solo video nuovi: se c'è già, la riga (con lo stato "visto") resta com'è. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNew(videos: List<VideoEntity>)

    @Query("DELETE FROM videos WHERE channelId NOT IN (:keep)")
    suspend fun deleteOtherChannels(keep: List<String>)

    @Query("DELETE FROM videos WHERE channelId = :channelId")
    suspend fun deleteChannel(channelId: String)
}

@Database(
    entities = [
        ChannelEntity::class, VideoEntity::class, SuggestionRunEntity::class,
        SuggestionCardEntity::class, DiscardedChannelEntity::class,
        ChannelGroupEntity::class, GroupMemberEntity::class,
    ],
    version = 11,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun channels(): ChannelDao
    abstract fun videos(): VideoDao
    abstract fun suggestions(): SuggestionDao
    abstract fun groups(): GroupDao

    /** Elimina un gruppo: i canali restano seguiti, perdono solo l'etichetta. */
    suspend fun deleteGroup(id: Long) = withTransaction {
        groups().deleteMembersOf(id)
        groups().deleteGroup(id)
    }

    /** Toglie un canale e i suoi video (dopo una disiscrizione dall'app). */
    suspend fun removeChannel(id: String) = withTransaction {
        videos().deleteChannel(id)
        channels().delete(id)
    }

    /** Sostituisce l'elenco delle iscrizioni, mantenendo le date note e togliendo i canali non più seguiti. */
    suspend fun replaceSubscriptions(subs: List<ChannelEntity>) = withTransaction {
        val known = channels().allNow().associateBy { it.id }
        // Ultimo video e campanella restano quelli salvati: l'elenco di YouTube non li conosce.
        channels().upsert(subs.map { s ->
            known[s.id]?.let { k -> s.copy(lastVideoAt = k.lastVideoAt, bell = k.bell, bellSince = k.bellSince, member = k.member) } ?: s
        })
        val ids = subs.map { it.id }
        channels().deleteOthers(ids)
        videos().deleteOtherChannels(ids)
    }

    companion object {
        /** Versione 2: colonna "watched" nei video. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE videos ADD COLUMN watched INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Versione 3: tabella delle generazioni di suggerimenti. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS suggestion_runs (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, createdAt INTEGER NOT NULL, model TEXT NOT NULL, " +
                        "inputTokens INTEGER NOT NULL, outputTokens INTEGER NOT NULL, costUsd REAL, resultJson TEXT, error TEXT)"
                )
            }
        }

        /** Versione 4: verifica dei suggerimenti, schede e canali scartati. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE suggestion_runs ADD COLUMN verifyNote TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS suggestion_cards (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, runId INTEGER NOT NULL, channelId TEXT NOT NULL, " +
                        "title TEXT NOT NULL, avatarUrl TEXT, subscribers INTEGER, reason TEXT NOT NULL, kind TEXT NOT NULL, " +
                        "recentTitles TEXT NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_suggestion_cards_runId ON suggestion_cards (runId)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS discarded_channels (" +
                        "channelId TEXT NOT NULL, title TEXT NOT NULL, discardedAt INTEGER NOT NULL, PRIMARY KEY(channelId))"
                )
            }
        }

        /** Versione 5: generazioni automatiche. */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE suggestion_runs ADD COLUMN automatic INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE videos ADD COLUMN watchLaterAt INTEGER")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `channel_groups` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `channel_group_members` (`groupId` INTEGER NOT NULL, `channelId` TEXT NOT NULL, " +
                        "PRIMARY KEY(`groupId`, `channelId`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_channel_group_members_channelId` ON `channel_group_members` (`channelId`)")
            }
        }

        /** Versione 8 (build 39): History, punto di ripresa e video finiti. */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE videos ADD COLUMN openedAt INTEGER")
                db.execSQL("ALTER TABLE videos ADD COLUMN positionSeconds INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE videos ADD COLUMN finishedAt INTEGER")
            }
        }

        /** Versione 9 (build 41): "Not interested". */
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE videos ADD COLUMN hiddenAt INTEGER")
            }
        }

        /** Versione 10 (build 42): campanella sui canali e video già notificati. */
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE channels ADD COLUMN bell INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE channels ADD COLUMN bellSince INTEGER")
                db.execSQL("ALTER TABLE videos ADD COLUMN notifiedAt INTEGER")
            }
        }

        /** Versione 11 (build 44): canali di cui si è membri e video solo per membri. */
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE channels ADD COLUMN member INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE videos ADD COLUMN membersOnly INTEGER NOT NULL DEFAULT 0")
            }
        }

        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "iscrizioni.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
                .build().also { instance = it }
        }
    }
}
