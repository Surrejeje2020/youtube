package io.github.surrejeje2020.iscrizioni

import android.app.Application
import io.github.surrejeje2020.iscrizioni.data.ErrorLog
import io.github.surrejeje2020.iscrizioni.data.QuotaTracker

/** Inizializzazioni comuni all'app e all'aggiornamento automatico in background. */
class IscrizioniApp : Application() {
    override fun onCreate() {
        super.onCreate()
        QuotaTracker.init(this)
        ErrorLog.init(this)
        // Un crash finisce nel log degli errori (prime righe dello stack), poi l'app si chiude come sempre.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val trace = e.stackTrace.take(6).joinToString(" ← ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                ErrorLog.add("Crash", "${e.javaClass.simpleName}: ${e.message} · $trace")
            }
            previous?.uncaughtException(thread, e)
        }
    }
}
