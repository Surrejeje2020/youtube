package io.github.surrejeje2020.iscrizioni.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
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
)

@Dao
interface ChannelDao {
    @Query("SELECT * FROM channels ORDER BY title COLLATE NOCASE")
    fun all(): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels")
    suspend fun allNow(): List<ChannelEntity>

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

    @Query("SELECT id FROM videos WHERE id IN (:ids)")
    suspend fun existing(ids: List<String>): List<String>

    @Upsert
    suspend fun upsert(videos: List<VideoEntity>)

    @Query("DELETE FROM videos WHERE channelId NOT IN (:keep)")
    suspend fun deleteOtherChannels(keep: List<String>)
}

@Database(entities = [ChannelEntity::class, VideoEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun channels(): ChannelDao
    abstract fun videos(): VideoDao

    /** Sostituisce l'elenco delle iscrizioni, mantenendo le date note e togliendo i canali non più seguiti. */
    suspend fun replaceSubscriptions(subs: List<ChannelEntity>) = withTransaction {
        val known = channels().allNow().associateBy { it.id }
        channels().upsert(subs.map { it.copy(lastVideoAt = known[it.id]?.lastVideoAt) })
        val ids = subs.map { it.id }
        channels().deleteOthers(ids)
        videos().deleteOtherChannels(ids)
    }

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "iscrizioni.db")
                .build().also { instance = it }
        }
    }
}
