package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.config.SetupMeta

/**
 * The [SeenLog] as ODMain keeps it in its private files: [HEADER] and the time it was written, `odmain-seen|1|<at>`,
 * then one line per entry, oldest first, `at|kind|count|read|uid|type|title|author`, with an empty field for a type,
 * title or author not known. A file can be planted or damaged, so [parse] reads it as untrusted text: a line is taken
 * only when every field is exactly what [format] writes, and an entry dated after now or older than 24 h is dropped;
 * each line left out is counted, for the AUDIT line. It keeps titles and author callsigns, never a position, a
 * description or a creator uid. It never throws.
 */
object SeenLogText {
    const val HEADER = "odmain-seen|1"

    /**
     * The longest text, in characters and in UTF-8 bytes: [SeenLog.MAX_ENTRIES] of the longest lines [format] writes
     * fit, so it keeps every entry; a store reads no more.
     */
    const val MAX_TEXT = 640 * 1024
    private const val FIELDS = 8
    private val COUNT = Regex("[1-9][0-9]{0,3}")

    /** [log]'s entries at [now], each dated no later than now: the clock may have been set back since they were stamped. */
    fun format(
        log: SeenLog,
        now: Long,
    ): String = (listOf("$HEADER|$now") + log.entries.map { line(it, minOf(it.at, now)) }).joinToString("\n")

    /**
     * The log [text] holds at [now], written no later than now, and how many lines it left out; text over [MAX_TEXT] is
     * refused whole, as one.
     */
    fun parse(
        text: String?,
        now: Long,
    ): Parsed<SeenLog> {
        val log = SeenLog()
        if (text == null) return Parsed(log, 0)
        if (text.length > MAX_TEXT) return Parsed(log, 1)
        val lines = text.split('\n').filter { it.isNotEmpty() }
        if (lines.isEmpty()) return Parsed(log, 0)
        val saved =
            lines[0]
                .removePrefix("$HEADER|")
                .takeIf { it != lines[0] && SetupMeta.NUMBER.matches(it) }
                ?.toLong() ?: return Parsed(log, lines.size)
        val kept = lines.drop(1).mapNotNull { entry(it)?.takeIf { e -> e.at in now - SeenLog.DAY_MS..now } }
        val dropped = log.restore(kept, minOf(saved, now))
        return Parsed(log, lines.size - 1 - kept.size + dropped)
    }

    private fun line(
        e: SeenEntry,
        at: Long,
    ): String =
        listOf(
            at.toString(),
            e.kind.wire,
            e.count.toString(),
            if (e.read) "1" else "0",
            e.uid,
            e.cotType.orEmpty(),
            e.title.orEmpty(),
            e.author.orEmpty(),
        ).joinToString("|")

    // The entry on [line], or null unless every field is exactly what [format] writes.
    private fun entry(line: String): SeenEntry? {
        val f = line.split('|').takeIf { it.size == FIELDS } ?: return null
        val at = f[0].takeIf(SetupMeta.NUMBER::matches)?.toLong() ?: return null
        val kind = SeenKind.entries.firstOrNull { it.wire == f[1] } ?: return null
        val count = f[2].takeIf(COUNT::matches)?.toInt() ?: return null
        val read =
            when (f[3]) {
                "1" -> true
                "0" -> false
                else -> return null
            }
        return try {
            SeenEntry(at, kind, f[4], f[5].ifEmpty { null }, f[6].ifEmpty { null }, f[7].ifEmpty { null }, read, count)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
