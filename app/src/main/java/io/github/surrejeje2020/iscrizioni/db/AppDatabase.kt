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
)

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
)

/** Titolo di un video con il suo canale: serve al prompt dei suggerimenti. */
data class ChannelTitle(val channelId: String, val title: String)

@Dao
interface SuggestionDao {
    @Query("SELECT * FROM suggestion_runs ORDER BY createdAt DESC")
    fun all(): Flow<List<SuggestionRunEntity>>

    @Insert
    suspend fun insert(run: SuggestionRunEntity): Long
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
        SELECT c.*, (SELECT COUNT(*) FROM videos v WHERE v.channelId = c.id AND v.watched = 0) AS unwatched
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

    @Query("UPDATE channels SET lastVideoAt = :at WHERE id = :id AND (lastVideoAt IS NULL OR lastVideoAt < :at)")
    suspend fun bumpLastVideo(id: String, at: Long)
}

@Dao
interface VideoDao {
    @Query("SELECT * FROM videos ORDER BY publishedAt DESC LIMIT :limit")
    fun latest(limit: Int): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos WHERE channelId = :channelId ORDER BY publishedAt DESC")
    fun ofChannel(channelId: String): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos WHERE watched = 0 ORDER BY publishedAt DESC LIMIT :limit")
    fun latestUnwatched(limit: Int): Flow<List<VideoEntity>>

    @Query("SELECT channelId, title FROM videos ORDER BY publishedAt DESC")
    suspend fun titlesNewestFirst(): List<ChannelTitle>

    /** Tutti i video non visti, dal più recente: la scheda Novità. */
    @Query("SELECT * FROM videos WHERE watched = 0 ORDER BY publishedAt DESC")
    fun unwatched(): Flow<List<VideoEntity>>

    @Query("SELECT COUNT(*) FROM videos WHERE watched = 0")
    fun unwatchedCount(): Flow<Int>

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
}

@Database(entities = [ChannelEntity::class, VideoEntity::class, SuggestionRunEntity::class], version = 3, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun channels(): ChannelDao
    abstract fun videos(): VideoDao
    abstract fun suggestions(): SuggestionDao

    /** Sostituisce l'elenco delle iscrizioni, mantenendo le date note e togliendo i canali non più seguiti. */
    suspend fun replaceSubscriptions(subs: List<ChannelEntity>) = withTransaction {
        val known = channels().allNow().associateBy { it.id }
        channels().upsert(subs.map { it.copy(lastVideoAt = known[it.id]?.lastVideoAt) })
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

        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "iscrizioni.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build().also { instance = it }
        }
    }
}
