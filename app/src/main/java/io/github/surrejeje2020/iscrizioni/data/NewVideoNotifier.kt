package io.github.surrejeje2020.iscrizioni.data

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.surrejeje2020.iscrizioni.R
import io.github.surrejeje2020.iscrizioni.db.VideoEntity
import io.github.surrejeje2020.iscrizioni.ui.PlayerActivity
import io.github.surrejeje2020.iscrizioni.ui.formatDuration
import io.github.surrejeje2020.iscrizioni.ui.openInYouTubeMusic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime
import java.util.concurrent.TimeUnit

/**
 * Notifiche dei nuovi video (build 42): una per video dei canali con la campanella, riunite sotto un riepilogo.
 * Tocco: si apre il player dell'app. Pulsanti: YouTube Music e Watch later.
 */
object NewVideoNotifier {
    private const val CHANNEL_ID = "new_videos"
    private const val GROUP = "new_videos"
    private const val SUMMARY_ID = 2000
    private const val BELL_WORK = "bell-check"
    const val EXTRA_VIDEO = "video_id"
    const val EXTRA_NOTIFICATION = "notification_id"

    /** Dopo un aggiornamento in background: notifica i video nuovi, salvo ore di silenzio o notifiche spente. */
    suspend fun notifyPending(context: Context) {
        val settings = SettingsStore(context)
        if (!settings.notifyNewVideos.first() || !allowed(context)) return
        if (settings.quietHours.first() && isQuietNow()) return
        val repo = FeedRepository.get(context)
        val videos = repo.toNotify()
        if (videos.isEmpty()) return
        videos.forEach { post(context, it) }
        repo.markNotified(videos.map { it.id })
        postSummary(context)
    }

    /** "Send test notification": l'ultimo video salvato, senza segnarlo come notificato. */
    fun sendTest(context: Context) {
        CoroutineScope(Dispatchers.IO).launch {
            val video = FeedRepository.get(context).latestNow() ?: return@launch
            if (!allowed(context)) return@launch
            post(context, video)
            postSummary(context)
        }
    }

    fun allowed(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Fra le 23 e le 7 le notifiche aspettano: i video restano da notificare al primo controllo dopo. */
    private fun isQuietNow(): Boolean = LocalTime.now().let { it.hour >= 23 || it.hour < 7 }

    private fun ensureChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "New videos", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "New videos from channels with the bell on"
            }
        )
    }

    private suspend fun post(context: Context, video: VideoEntity) {
        ensureChannel(context)
        val id = video.id.hashCode()
        val thumb = video.thumbnailUrl?.let { loadBitmap(it) }
        val open = PendingIntent.getActivity(
            context, id,
            if (video.membersOnly) {
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse("vnd.youtube:${video.id}")).setPackage("com.google.android.youtube")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } else {
                PlayerActivity.intent(context, video.id, video.title, video.channelTitle, video.publishedAt, fromNotification = true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val music = PendingIntent.getActivity(
            context, id + 1,
            Intent(context, OpenInMusicActivity::class.java).putExtra(EXTRA_VIDEO, video.id).putExtra(EXTRA_NOTIFICATION, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val later = PendingIntent.getBroadcast(
            context, id + 2,
            Intent(context, WatchLaterReceiver::class.java).putExtra(EXTRA_VIDEO, video.id).putExtra(EXTRA_NOTIFICATION, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val subtitle = video.channelTitle + if (video.durationSeconds > 0) " · " + formatDuration(video.durationSeconds) else ""
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setColor(0xFFE95420.toInt())
            .setContentTitle(video.title)
            .setContentText(subtitle)
            .setSubText(video.channelTitle)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setGroup(GROUP)
            .setWhen(video.publishedAt)
            .setShowWhen(true)
            .addAction(0, "YouTube Music", music)
            .addAction(0, "Watch later", later)
        if (thumb != null) {
            builder.setLargeIcon(thumb)
                .setStyle(NotificationCompat.BigPictureStyle().bigPicture(thumb).bigLargeIcon(null as Bitmap?).setSummaryText(subtitle))
        }
        context.getSystemService(NotificationManager::class.java).notify(id, builder.build())
    }

    private fun postSummary(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val count = nm.activeNotifications.count { it.notification.group == GROUP && it.id != SUMMARY_ID }
        if (count < 2) return
        val summary = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setColor(0xFFE95420.toInt())
            .setContentTitle("$count new videos")
            .setStyle(NotificationCompat.InboxStyle().setSummaryText("RossTube"))
            .setGroup(GROUP)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .build()
        nm.notify(SUMMARY_ID, summary)
    }

    private suspend fun loadBitmap(url: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            (java.net.URL(url).openConnection() as java.net.HttpURLConnection).run {
                connectTimeout = 8000; readTimeout = 8000
                inputStream.use { BitmapFactory.decodeStream(it) }
            }
        }.getOrNull()
    }

    fun cancel(context: Context, notificationId: Int) {
        context.getSystemService(NotificationManager::class.java).cancel(notificationId)
    }

    /** Controllo rapido dei canali con la campanella ogni N minuti (0 = spento). */
    fun scheduleBellCheck(context: Context, minutes: Int) {
        val wm = WorkManager.getInstance(context)
        if (minutes <= 0) {
            wm.cancelUniqueWork(BELL_WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<BellCheckWorker>(minutes.toLong().coerceAtLeast(15), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(BELL_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** All'avvio dell'app. */
    fun ensureScheduled(context: Context) {
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val s = SettingsStore(app)
            scheduleBellCheck(app, if (s.notifyNewVideos.first()) s.bellCheckMinutes.first() else 0)
        }
    }
}

class BellCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        QuotaTracker.init(applicationContext)
        ErrorLog.init(applicationContext)
        FeedRepository.get(applicationContext).syncBellChannels()
        NewVideoNotifier.notifyPending(applicationContext)
        return Result.success()
    }
}

/** Pulsante "Watch later" della notifica. */
class WatchLaterReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val videoId = intent.getStringExtra(NewVideoNotifier.EXTRA_VIDEO) ?: return
        NewVideoNotifier.cancel(context, intent.getIntExtra(NewVideoNotifier.EXTRA_NOTIFICATION, 0))
        FeedRepository.get(context).inBackground { setWatchLater(videoId, true) }
    }
}

/** Pulsante "YouTube Music" della notifica: segna il video come aperto e lo passa a YouTube Music. */
class OpenInMusicActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val videoId = intent.getStringExtra(NewVideoNotifier.EXTRA_VIDEO)
        if (videoId != null) {
            NewVideoNotifier.cancel(this, intent.getIntExtra(NewVideoNotifier.EXTRA_NOTIFICATION, 0))
            FeedRepository.get(this).inBackground { setOpened(videoId) }
            openInYouTubeMusic(this, videoId)
        }
        finish()
    }
}
