package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.config.SetupMeta

/**
 * The [SeenLog] as ODMain keeps it in its private files: [HEADER], the time it was written and the log's
 * [SeenLog.since], `odmain-seen|1|<at>|<since>`; a line per gap, `G|from|to|kind`; then one line per entry, oldest
 * first, `at|kind|count|read|uid|type|title|author`, with an empty field for a type, title or author not known. A file
 * can be planted or damaged, so [parse] reads it as untrusted text: a line is taken only when every field is exactly
 * what [format] writes, and an entry or the end of a gap dated after now or older than [SeenLog.KEEP_MS] is dropped;
 * each line left out is counted, for the AUDIT line. It keeps titles and author callsigns, never a position, a
 * description or a creator uid. It never throws.
 */
object SeenLogText {
    const val HEADER = "odmain-seen|1"

    /**
     * The longest text, in characters and in UTF-8 bytes: [SeenLog.MAX_ENTRIES] and [SeenLog.MAX_GAPS] of the longest
     * lines [format] writes fit, so it keeps every one; a store reads no more.
     */
    const val MAX_TEXT = 640 * 1024
    private const val FIELDS = 8
    private const val GAP = "G"
    private const val GAP_FIELDS = 4
    private const val HEADER_FIELDS = 4
    private val COUNT = Regex("[1-9][0-9]{0,3}")

    /**
     * [log] at [now], its gaps and entries, each entry dated no later than now: the clock may have been set back since
     * they were stamped.
     */
    fun format(
        log: SeenLog,
        now: Long,
    ): String {
        val gaps = log.gaps.map { "$GAP|${it.from}|${it.to}|${it.kind.wire}" }
        return (listOf("$HEADER|$now|${log.since}") + gaps + log.entries.map { line(it, minOf(it.at, now)) }).joinToString("\n")
    }

    /**
     * The log [text] holds at the start, [now], written no later than now, and how many lines it left out; text over
     * [MAX_TEXT] is refused whole, as one. A log not read back watches from now.
     */
    fun parse(
        text: String?,
        now: Long,
    ): Parsed<SeenLog> {
        val log = SeenLog(now)
        if (text == null) return Parsed(log, 0)
        if (text.length > MAX_TEXT) return Parsed(log, 1)
        val lines = text.split('\n').filter { it.isNotEmpty() }
        if (lines.isEmpty()) return Parsed(log, 0)
        val head = lines[0].split('|')
        if (head.size != HEADER_FIELDS || head.take(2).joinToString("|") != HEADER || !head.drop(2).all(SetupMeta.NUMBER::matches)) {
            return Parsed(log, lines.size)
        }
        val body = lines.drop(1)
        val oldest = now - SeenLog.KEEP_MS
        val gaps = body.mapNotNull { gap(it)?.takeIf { g -> g.to in oldest..now } }
        val kept = body.mapNotNull { entry(it)?.takeIf { e -> e.at in oldest..now } }
        val dropped = log.restore(kept, gaps, minOf(head[2].toLong(), now), head[3].toLong(), now)
        return Parsed(log, body.size - gaps.size - kept.size + dropped)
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

    // The gap on [line], or null unless every field is exactly what [format] writes.
    private fun gap(line: String): SeenGap? {
        val f = line.split('|').takeIf { it.size == GAP_FIELDS && it[0] == GAP } ?: return null
        val (from, to) = f.subList(1, 3).map { it.takeIf(SetupMeta.NUMBER::matches)?.toLong() ?: return null }
        val kind = GapKind.entries.firstOrNull { it.wire == f[3] } ?: return null
        return if (to - from < SeenLog.MIN_GAP_MS) null else SeenGap(from, to, kind)
    }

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
