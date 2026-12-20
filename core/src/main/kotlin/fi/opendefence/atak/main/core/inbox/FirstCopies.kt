package fi.opendefence.atak.main.core.inbox

/**
 * Holds the alert of a report's first copy that came by ATAK's add or refresh, for the import event that follows and
 * says how it came: ATAK adds an imported item to its group first. The import routes it, caught up or live; one with
 * no import within [WAIT_MS] goes as live ([due]). At most [cap] held; past it a first copy alerts at once.
 * Times are monotonic. Not thread-safe.
 */
class FirstCopies(
    private val cap: Int = MAX,
) {
    private val held = LinkedHashMap<String, Long>()

    /** [change] of [uid] from an add or a refresh at [now]: a new report's [Change.RAISED] is held, [Change.SILENT] for now. */
    fun early(
        uid: String,
        change: Change,
        now: Long,
    ): Change {
        if (change != Change.RAISED || (uid !in held && held.size >= cap)) return change
        held.remove(uid)
        held[uid] = now
        return Change.SILENT
    }

    /** The import of [uid] gave [change]: a held first copy is [Change.RAISED] now, unless the import changed it again. */
    fun imported(
        uid: String,
        change: Change,
    ): Change {
        if (held.remove(uid) == null) return change
        return if (change == Change.IGNORED || change == Change.SILENT) Change.RAISED else change
    }

    /** The uids held [WAIT_MS] or more at [now], let go: each raised as a live arrival. */
    fun due(now: Long): List<String> {
        val out = held.filterValues { now - it >= WAIT_MS }.keys.toList()
        out.forEach(held::remove)
        return out
    }

    companion object {
        const val WAIT_MS = 2_000L
        const val MAX = 256
    }
}
