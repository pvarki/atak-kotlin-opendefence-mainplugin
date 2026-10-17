package fi.opendefence.atak.main.core

/**
 * Counts refusals for the AUDIT log, so that a flood never floods it: the first of a kind is told at once, then at most
 * one count per [periodMs] (monotonic milliseconds), covering every refusal of that kind since the last line. A count
 * held when a burst stops is told by [due] once its period is over, or by [drain]. It holds kinds and counts only,
 * never content.
 */
class Tally(
    val periodMs: Long = MINUTE_MS,
) {
    private val windows = mutableMapOf<String, Window>()

    /** Notes a refusal of [kind] at [now]: the count to log now, or null to stay quiet. [kind] is a fixed word. */
    fun note(
        kind: String,
        now: Long,
    ): Int? {
        val window = windows[kind]
        if (window != null && now - window.start < periodMs) {
            window.held++
            return null
        }
        windows[kind] = Window(now)
        return (window?.held ?: 0) + 1
    }

    /** Whether a count waits to be told. */
    val holding: Boolean get() = windows.values.any { it.held > 0 }

    /** The counts held for the kinds whose period is over at [now], to log now; the next refusal is told at once. */
    fun due(now: Long): Map<String, Int> = take(all = false, now)

    /** Every count held, to log now, e.g. when ODMain stops. */
    fun drain(): Map<String, Int> = take(all = true, 0)

    // The counts held for every kind, or for the kinds whose period is over at [now].
    private fun take(
        all: Boolean,
        now: Long,
    ): Map<String, Int> {
        val counts = windows.filterValues { it.held > 0 && (all || now - it.start >= periodMs) }.mapValues { it.value.held }
        counts.keys.forEach(windows::remove)
        return counts
    }

    private class Window(
        val start: Long,
    ) {
        var held = 0
    }

    private companion object {
        const val MINUTE_MS = 60_000L
    }
}
