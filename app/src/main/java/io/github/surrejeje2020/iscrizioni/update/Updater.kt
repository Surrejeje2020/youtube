package io.github.surrejeje2020.iscrizioni.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import io.github.surrejeje2020.iscrizioni.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Una release su GitHub con il suo APK. */
data class Release(val tag: String, val versionCode: Int, val apkUrl: String, val apkSize: Long)

/**
 * Aggiornamento in-app da GitHub Releases.
 * Il versionCode di una release si legge dal nome dell'APK: iscrizioni-vc<N>.apk
 */
object Updater {
    private val apkName = Regex("""-vc(\d+)\.apk$""")

    /** Legge l'ultima release pubblicata. Lancia un'eccezione con messaggio leggibile se qualcosa va storto. */
    suspend fun latestRelease(): Release = withContext(Dispatchers.IO) {
        val url = URL("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            setRequestProperty("Accept", "application/vnd.github+json")
            connectTimeout = 15_000
            readTimeout = 15_000
        }
        try {
            when (val code = conn.responseCode) {
                200 -> Unit
                404 -> error("Nessuna release trovata su GitHub.")
                403, 429 -> error("GitHub ha limitato le richieste: riprova tra qualche minuto.")
                else -> error("GitHub ha risposto con errore $code.")
            }
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val assets = json.getJSONArray("assets")
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val match = apkName.find(a.getString("name")) ?: continue
                return@withContext Release(
                    tag = json.getString("tag_name"),
                    versionCode = match.groupValues[1].toInt(),
                    apkUrl = a.getString("browser_download_url"),
                    apkSize = a.optLong("size", -1),
                )
            }
            error("L'ultima release non contiene un APK.")
        } finally {
            conn.disconnect()
        }
    }

    /** Scarica l'APK nella cache dell'app, riportando l'avanzamento da 0 a 1. */
    suspend fun download(context: Context, release: Release, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val out = File(dir, "update.apk")
            val conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 60_000
            }
            try {
                if (conn.responseCode != 200) error("Download fallito (errore ${conn.responseCode}).")
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.apkSize
                conn.inputStream.use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            done += n
                            if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            out
        }

    /** Consegna l'APK all'installatore di sistema, che chiede la conferma all'utente. */
    suspend fun install(context: Context, apk: File) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("update.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallResultReceiver::class.java)
            val pending = PendingIntent.getBroadcast(
                context, sessionId, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pending.intentSender)
        }
    }
}
