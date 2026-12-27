package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.FeedPoll

/** What [Leaving.settle] let go of: the marks to decide now. */
data class Settled(
    /** The marks to decide with what is known, by uid with their title: no more waiting ([ForYou.removed]). */
    val decided: Map<String, String?> = emptyMap(),
)

/**
 * My marks that left the map from a feed with no word yet on who removed them. A mark waits for a history read of its
 * feed that was sent after it began to wait, as only such a read holds what another device did before it left the map;
 * an earlier read may have been sent before the removal reached TAK. The rest wait for a flush, which the caller
 * times. Times are the phone's monotonic milliseconds. Map thread only.
 */
class Leaving {
    // The marks waiting, by uid: their title, and when each began to wait.
    private val waiting = LinkedHashMap<String, Wait>()

    private class Wait(
        val title: String?,
        val since: Long,
    )

    /** The uids waiting. */
    val uids: Set<String> get() = LinkedHashSet(waiting.keys)

    /** [uid], called [title], left the map at [now], and waits for a read of its feed sent after that. */
    fun wait(
        uid: String,
        title: String?,
        now: Long,
    ) {
        waiting.remove(uid)
        waiting[uid] = Wait(title, now)
    }

    /** The marks that have waited [WAIT_MS] or more at [now]: a timed flush lets go of these alone. */
    fun due(now: Long): Set<String> = waiting.filterValues { now - it.since >= WAIT_MS }.keys.toSet()

    /** [uid] is not waiting any more. */
    fun cancel(uid: String) {
        waiting.remove(uid)
    }

    /** Lets go of the marks that [back] says are on the map again. */
    fun dropIf(back: (String) -> Boolean) {
        waiting.keys.removeAll { back(it) }
    }

    /**
     * A round ended. [read] names the feeds whose history came, by name, with when its read was sent. [feedOf] names the
     * feed of a mark. Each mark waiting goes one way:
     * - its wait is over ([flush]), or it has no feed, or its feed's history was read by a read sent after it began to
     *   wait: [Settled.decided];
     * - else it waits on.
     */
    fun settle(
        feedOf: (String) -> String?,
        read: Map<String, Long> = emptyMap(),
        flush: Set<String> = emptySet(),
    ): Settled {
        val decided = LinkedHashMap<String, String?>()
        for ((uid, wait) in waiting.entries.toList()) {
            val feed = feedOf(uid)
            if (feed == null || uid in flush || read[feed]?.let { it > wait.since } == true) {
                decided[uid] = wait.title
                waiting.remove(uid)
            }
        }
        return Settled(decided)
    }

    companion object {
        /** How long a removal waits for its feed's history: a history round and a little. */
        const val WAIT_MS = FeedPoll.POLL_MS + FeedPoll.INBOX_MS
    }
}
