package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.handoff.FiresRegistry

/**
 * The carriers this device handed to Data Sync, a request's or an answer's, and whether TAK's change notice confirmed
 * each in time: what [MyMarks.tick] does for a mark, kept in memory only. A carrier handed over waits [MyMarks.TIMEOUT_MS]
 * for a notice that this device added it to its feed, [MyMarks.SET_TIMEOUT_MS] when more than [MyMarks.PACKAGE_ITEMS] went
 * at once, counted only while a TAK server is connected. One no notice confirmed in time has [failed].
 *
 * Nothing here holds, drops or resends a carrier: a check only says what the notices did and did not confirm. A failed one
 * tells its feed to [FeedReach] under the rule marks use ([tick]). Send, flush, take and retry never read [FeedReach]: its
 * mark picks the words on the card and the Sent row, and keeps a feed that is mine by its contact alone out of history
 * reads until a notice from it comes. At most [cap] carriers are checked, the oldest dropped first. Map thread only:
 * sends, notices and ticks all arrive there.
 */
class CarrierChecks(
    private val cap: Int = FiresRegistry.MAX_HELD,
) {
    // [at] is the monotonic clock when it was handed over; [timeoutMs] how long its notice may take.
    private data class Check(
        val feed: Feed,
        val at: Long,
        val timeoutMs: Long,
        val failed: Boolean = false,
    )

    private val checks = LinkedHashMap<String, Check>() // the one handed over longest ago first

    /**
     * The carriers [uids] were handed to Data Sync for [feed] at [elapsed], monotonic milliseconds. Each is checked from
     * now, even if it failed before.
     */
    fun handed(
        uids: List<String>,
        feed: Feed,
        elapsed: Long,
    ) {
        val timeoutMs = if (uids.size > MyMarks.PACKAGE_ITEMS) MyMarks.SET_TIMEOUT_MS else MyMarks.TIMEOUT_MS
        for (uid in uids) {
            checks.remove(uid)
            checks[uid] = Check(feed, elapsed, timeoutMs)
        }
        while (checks.size > cap) checks.remove(checks.keys.first())
    }

    /**
     * TAK's change notice [change], from the server [connect] (ATAK's `host:port:proto`), says the device [self] added a
     * carrier to its feed: that carrier is confirmed and no longer checked. A removal, another creator, a creator not given,
     * another feed name or another host confirms nothing. Whether the carrier confirmed had failed.
     */
    fun noticed(
        change: FeedChange,
        connect: String,
        self: String?,
    ): Boolean {
        var failed = false
        for (c in change.changes) {
            if (c.kind != ContentKind.ADDED || !c.madeBy(self)) continue
            val check = checks[c.uid]?.takeIf { it.feed.matches(connect, change.feed) } ?: continue
            checks.remove(c.uid)
            if (check.failed) failed = true
        }
        return failed
    }

    /** The carrier [uid] is known to have reached its feed: no longer checked. Whether it had failed. */
    fun reached(uid: String): Boolean = checks.remove(uid)?.failed == true

    /**
     * The timeouts, with the TAK server's [link] up, or null when it is not: the uids that failed on this tick, each once.
     * Offline time never counts, and a break of the link restarts the wait from the reconnect. Only a carrier handed over
     * while the link had been up since before it says its feed to [unconfirmed], as [MyMarks.tick] does.
     */
    fun tick(
        link: Link?,
        unconfirmed: (Feed) -> Unit = {},
    ): List<String> {
        if (link == null) return emptyList()
        val failed = mutableListOf<String>()
        for ((uid, check) in checks.entries.toList()) {
            if (check.failed || link.now - maxOf(check.at, link.since) < check.timeoutMs) continue
            checks[uid] = check.copy(failed = true)
            failed += uid
            if (link.since <= check.at) unconfirmed(check.feed)
        }
        return failed
    }

    /** The feed the carrier [uid] was handed to, while no notice confirmed it in time; else null. */
    fun failed(uid: String): Feed? = checks[uid]?.takeIf { it.failed }?.feed
}
