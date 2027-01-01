package fi.opendefence.atak.main.core.send

/**
 * The TAK link on the monotonic clock (`SystemClock.elapsedRealtime`) as a tick saw it: [now], and [since] when it came up
 * with no break any tick could see.
 */
data class Link(
    val now: Long,
    val since: Long,
)

/**
 * Since when a TAK server has been connected without a break, as the map's thread polls it each second. A break is a tick
 * that saw none connected, or one that came more than [GAP_MS] after the one before, as when the thread stalled or the
 * phone slept: a disconnect in that gap went unseen. Map thread only.
 */
class LinkWatch {
    private var since: Long? = null
    private var last: Long? = null

    /** The link at [now], monotonic milliseconds, with a server [connected] or not; null while none is. */
    fun at(
        connected: Boolean,
        now: Long,
    ): Link? {
        val before = last
        last = now
        if (!connected || before == null || now - before !in 0..GAP_MS) since = null
        if (!connected) return null
        return Link(now, since ?: now.also { since = it })
    }

    companion object {
        const val GAP_MS = 5_000L
    }
}
