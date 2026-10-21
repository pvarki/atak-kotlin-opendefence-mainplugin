package fi.opendefence.atak.main.core.handoff

/**
 * At most [limit] messages a minute from one provider: the first over it is [Verdict.RATE], reported once in that
 * minute, and the rest are [Verdict.DROPPED]. It keeps the windows of at most [MAX_WINDOWS] providers and drops a
 * further provider's message, so a flood of provider ids leaves bounded state. Not thread-safe.
 */
internal class Rates(
    private val limit: Int,
) {
    private val windows = mutableMapOf<String, Window>()

    /** Counts a message of [provider] at [now], monotonic milliseconds: null while within the limit, else the verdict. */
    fun note(
        provider: String,
        now: Long,
    ): Verdict? {
        windows.entries.removeAll { now - it.value.start >= MINUTE_MS }
        val window =
            windows[provider] ?: Window(now).also {
                if (windows.size >= MAX_WINDOWS) return Verdict.DROPPED
                windows[provider] = it
            }
        window.count++
        if (window.count <= limit) return null
        if (window.reported) return Verdict.DROPPED
        window.reported = true
        return Verdict.RATE
    }

    private class Window(
        val start: Long,
    ) {
        var count = 0
        var reported = false
    }

    private companion object {
        const val MINUTE_MS = 60_000L

        // Bounds the state a flood of provider ids can leave behind.
        const val MAX_WINDOWS = 16
    }
}
