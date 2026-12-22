package io.github.surrejeje2020.iscrizioni.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** Aggiornamento automatico con WorkManager: solo con rete e batteria non scarica; poi le notifiche dei canali con la campanella. */
object BackgroundSync {
    private const val WORK_NAME = "sync-periodico"

    /** All'avvio dell'app: pianifica secondo l'intervallo salvato (senza far ripartire il conteggio). */
    fun ensureScheduled(context: Context) {
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            schedule(app, SettingsStore(app).syncIntervalHours.first(), ExistingPeriodicWorkPolicy.UPDATE)
        }
    }

    /** Quando l'utente cambia l'intervallo: 0 lo spegne. */
    fun schedule(context: Context, hours: Int, policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE) {
        val wm = WorkManager.getInstance(context)
        if (hours <= 0) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<SyncWorker>(hours.toLong(), TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, policy, request)
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        QuotaTracker.init(applicationContext)
        ErrorLog.init(applicationContext)
        val repo = FeedRepository.get(applicationContext)
        repo.sync(source = "Automatic refresh")
        NewVideoNotifier.notifyPending(applicationContext)
        val error = (repo.status.value as? SyncStatus.Failed)?.message
        SettingsStore(applicationContext).setLastBackgroundRun(System.currentTimeMillis(), error)
        // Niente nuovi tentativi ravvicinati: ci riprova al prossimo giro (risparmia quota e batteria).
        return Result.success()
    }
}
