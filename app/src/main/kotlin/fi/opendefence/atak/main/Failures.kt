package fi.opendefence.atak.main

import android.os.SystemClock
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.Tally

/**
 * What failed at the top of one of ODMain's own threads, counted for the AUDIT log through a [Tally]: the first of a kind
 * at once, then one count a period, and a count still held is told at the next failure or when [stop] is called. Kinds
 * and counts only, never an exception's class or message, which could carry content. A thread that catches what its
 * work throws has nowhere to rethrow it to: in ATAK's process an exception that escapes a thread ends ATAK. Safe on
 * any thread.
 */
internal class Failures(
    private val log: PluginLog,
) {
    private val tally = Tally()

    /** Counts one failure of [kind], a fixed phrase such as `in a TAK server call`. */
    @Synchronized
    fun note(kind: String) {
        val now = SystemClock.elapsedRealtime()
        tally.note(kind, now)?.let { tell(kind, it) }
        tally.due(now).forEach { (due, count) -> tell(due, count) }
    }

    /** Tells every count held. */
    @Synchronized
    fun stop() = tally.drain().forEach { (kind, count) -> tell(kind, count) }

    private fun tell(
        kind: String,
        count: Int,
    ) = log.audit("failures: $count $kind")
}
