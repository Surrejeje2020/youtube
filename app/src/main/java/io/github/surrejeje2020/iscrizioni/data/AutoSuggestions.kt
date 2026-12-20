package io.github.surrejeje2020.iscrizioni.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.surrejeje2020.iscrizioni.MainActivity
import io.github.surrejeje2020.iscrizioni.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Fase 12: suggerimenti automatici una volta al mese (scelta dell'utente), solo con Wi-Fi.
 * Un controllo giornaliero guarda se dall'ultima generazione riuscita sono passati 30 giorni.
 */
object AutoSuggestions {
    private const val PERIODIC = "suggerimenti-mensili"
    private const val NOW = "suggerimenti-prova"
    const val INTERVAL_DAYS = 30L
    private const val CHANNEL_ID = "suggerimenti"
    const val EXTRA_OPEN_TAB = "open_tab"

    fun ensureScheduled(context: Context) {
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch { schedule(app, SettingsStore(app).autoSuggestions.first()) }
    }

    fun schedule(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(PERIODIC)
            return
        }
        val request = PeriodicWorkRequestBuilder<AutoSuggestionsWorker>(1, TimeUnit.DAYS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Prova: fa subito la generazione automatica, come se fosse scaduto il mese (serve solo la rete). */
    fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<AutoSuggestionsWorker>()
            .setInputData(workDataOf(AutoSuggestionsWorker.KEY_FORCE to true))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, request)
    }

    /** Notifica discreta: tocca e si apre la scheda Suggerimenti. */
    fun notifyReady(context: Context, cards: Int) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Suggerimenti", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Quando sono pronti i suggerimenti automatici di canali nuovi"
            }
        )
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN_TAB, "Suggerimenti")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Nuovi suggerimenti pronti")
            .setContentText(if (cards == 1) "1 canale da scoprire" else "$cards canali da scoprire")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        nm.notify(1, notification)
    }
}

class AutoSuggestionsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        QuotaTracker.init(applicationContext)
        ErrorLog.init(applicationContext)
        val force = inputData.getBoolean(KEY_FORCE, false)
        val settings = SettingsStore(applicationContext)
        val repo = SuggestionsRepository.get(applicationContext)
        if (!force) {
            if (!settings.autoSuggestions.first()) return Result.success()
            val last = repo.lastSuccessfulRunAt()
            val due = last == null || System.currentTimeMillis() - last >= TimeUnit.DAYS.toMillis(AutoSuggestions.INTERVAL_DAYS)
            if (!due) return Result.success()
        }
        val runId = repo.generate(automatic = true) { }
        val cards = repo.visibleCardCount(runId)
        if (cards > 0) AutoSuggestions.notifyReady(applicationContext, cards)
        // Se fallisce, l'errore è già nel log e nella cronologia; riprova al prossimo controllo giornaliero.
        return Result.success()
    }

    companion object {
        const val KEY_FORCE = "force"
    }
}
