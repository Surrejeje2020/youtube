package io.github.surrejeje2020.iscrizioni.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Log degli errori sul telefono (al massimo 200 righe), da copiare dalla diagnostica.
 * Non contiene mai chiavi: ogni riga passa da [scrub] prima di essere scritta.
 */
object ErrorLog {
    private const val MAX_LINES = 200
    private val timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private var file: File? = null
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    fun init(context: Context) {
        if (file != null) return
        file = File(context.applicationContext.filesDir, "errori.log").also { f ->
            _lines.value = runCatching { f.readLines() }.getOrDefault(emptyList())
        }
    }

    @Synchronized
    fun add(where: String, message: String) {
        val line = "${LocalDateTime.now().format(timeFormat)} · $where · ${scrub(message).replace('\n', ' ')}"
        val updated = (_lines.value + line).takeLast(MAX_LINES)
        _lines.value = updated
        file?.let { f -> runCatching { f.writeText(updated.joinToString("\n", postfix = "\n")) } }
    }

    @Synchronized
    fun clear() {
        _lines.value = emptyList()
        file?.delete()
    }

    /** Toglie tutto ciò che somiglia a una chiave (YouTube "AIza…", Anthropic "sk-ant-…", parametri key=). */
    fun scrub(text: String): String = text
        .replace(Regex("AIza[0-9A-Za-z_\\-]{10,}"), "[chiave]")
        .replace(Regex("sk-ant-[0-9A-Za-z_\\-]+"), "[chiave]")
        .replace(Regex("(?i)(key|x-api-key|x-goog-api-key)=[^&\\s]+"), "$1=[chiave]")
}
