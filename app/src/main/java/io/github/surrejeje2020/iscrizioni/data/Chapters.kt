package io.github.surrejeje2020.iscrizioni.data

/** Un capitolo letto dalla descrizione di un video: inizio in secondi e titolo. */
data class Chapter(val startSeconds: Long, val title: String)

/**
 * Capitoli dalla descrizione, con le stesse regole di YouTube: almeno tre tempi, il primo a 0:00,
 * in ordine crescente. Accetta "00:00 Intro", "• 1:02:03 - Titolo" e anche "Intro 0:00".
 */
object Chapters {
    private const val TIME = """((?:\d{1,2}:)?\d{1,2}:\d{2})"""
    private val timeFirst = Regex("""^[^\p{L}\p{N}]*$TIME\s*[-–—:|.)\]]?\s*(.+)$""")
    private val timeLast = Regex("""^(.+?)\s*[-–—:|(\[]?\s*$TIME[)\]]?$""")

    fun parse(description: String?): List<Chapter> {
        if (description.isNullOrBlank()) return emptyList()
        val found = description.lineSequence().map { it.trim() }.mapNotNull { line ->
            timeFirst.find(line)?.let { m -> seconds(m.groupValues[1])?.let { Chapter(it, m.groupValues[2].trim()) } }
                ?: timeLast.find(line)?.let { m -> seconds(m.groupValues[2])?.let { Chapter(it, m.groupValues[1].trim()) } }
        }.filter { it.title.isNotEmpty() }.toList()
        // Dal primo 0:00 in poi, solo tempi crescenti: una riga qualsiasi con un orario ("ore 21:30") non rompe l'elenco.
        val start = found.indexOfFirst { it.startSeconds == 0L }
        if (start < 0) return emptyList()
        val out = mutableListOf(found[start])
        for (c in found.drop(start + 1)) if (c.startSeconds > out.last().startSeconds) out += c
        return if (out.size >= 3) out else emptyList()
    }

    private fun seconds(text: String): Long? {
        val parts = text.split(":").map { it.toLongOrNull() ?: return null }
        if (parts.drop(1).any { it >= 60 }) return null
        return parts.fold(0L) { acc, p -> acc * 60 + p }
    }
}
