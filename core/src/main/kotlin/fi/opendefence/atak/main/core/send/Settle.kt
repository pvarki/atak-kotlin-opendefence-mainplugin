package fi.opendefence.atak.main.core.send

/**
 * When the sends held while no TAK server was connected may go: once one has been connected for [MS] without a break.
 * Data Sync drops a send made while none is (ATAK-NOTES.md), and the wait is a margin after a reconnect. Not
 * thread-safe: the map's thread asks it each second.
 */
class Settle {
    private var since: Long? = null

    /** Whether held sends go now, with a server [connected] as of [now], monotonic milliseconds. A break starts again. */
    fun due(
        connected: Boolean,
        now: Long,
    ): Boolean {
        if (!connected) {
            since = null
            return false
        }
        val start = since ?: now.also { since = it }
        return now - start >= MS
    }

    companion object {
        const val MS = 15_000L
    }
}
