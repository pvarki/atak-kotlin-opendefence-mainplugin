package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.FeedPoll

/** What [Leaving.settle] let go of: the marks to decide now. */
data class Settled(
    /**
     * The uids of my marks that left with a feed TAK no longer has, by the feed's name: one FOR YOU row for each
     * feed.
     */
    val gone: Map<String, List<String>> = emptyMap(),
    /** The marks to decide with what is known, by uid with their title: no more waiting ([ForYou.removed]). */
    val decided: Map<String, String?> = emptyMap(),
)

/** How far [Leaving.settle] lets the marks waiting go with what is known. */
enum class Flush {
    /** A history round: a mark goes only by what the round says. */
    NONE,

    /** The timer: also the marks that waited [Leaving.WAIT_MS]. */
    DUE,

    /** Stop: every mark waiting. */
    ALL,
}

/**
 * My marks that left the map from a feed with no word yet on who removed them, and the feeds TAK answered no such feed
 * for, or a good list left out. A mark waits for a history read of its feed that was sent after it began to wait, as
 * only such a read holds what another device did before it left the map; an earlier read may have been sent before the
 * removal reached TAK. It is decided at once when its feed is gone: Data Sync asks before it removes the marks of a
 * feed deleted on the server, so they may leave the map after the round that found it gone, and a feed gone is kept
 * [keepMs] for them. The rest wait until the caller's timer lets go of those that waited [WAIT_MS] ([Flush.DUE]), or
 * until stop ([Flush.ALL]). Times are the phone's monotonic milliseconds.
 * Map thread only.
 */
class Leaving(
    private val keepMs: Long = GONE_KEEP_MS,
    // Room for every feed one list drops: a list holds at most MAX_READ, and a smaller cap could evict one of mine.
    private val maxGone: Int = FeedDirectory.MAX_READ,
) {
    // The marks waiting, by uid: their title, and when each began to wait.
    private val waiting = LinkedHashMap<String, Wait>()

    // The feeds TAK answered no such feed for, or a good list left out, by name: when the read that said so was sent,
    // and the one FOR YOU row of the feed, kept while the feed stays gone.
    private val feedsGone = LinkedHashMap<String, Gone>()

    private class Wait(
        val title: String?,
        val since: Long,
    )

    private class Gone(
        val sentAt: Long,
        var key: String? = null,
        var count: Int = 0,
    )

    /** The uids waiting. */
    internal val uids: Set<String> get() = LinkedHashSet(waiting.keys)

    /** [uid], called [title], left the map at [now], and waits for a read of its feed sent after that. */
    fun wait(
        uid: String,
        title: String?,
        now: Long,
    ) {
        waiting.remove(uid)
        waiting[uid] = Wait(title, now)
    }

    /** [uid] is not waiting any more. */
    fun cancel(uid: String) {
        waiting.remove(uid)
    }

    /** Lets go of the marks that [back] says are on the map again. */
    fun dropIf(back: (String) -> Boolean) {
        waiting.keys.removeAll { back(it) }
    }

    /**
     * A round ended at [now]. [read] names the feeds whose history came, by name, with when its read was sent; [gone]
     * those TAK has no longer, answering 404 or 410 or leaving them out of a good list, the same. [feedOf] names the
     * feed of a mark. A feed read again after it was found gone is not gone. Each mark waiting goes one way:
     * - its feed is gone: [Settled.gone], one row for the feed's marks;
     * - [flush] lets it go (stop, or the timer for one that has waited [WAIT_MS]), or it has no feed, or its feed's
     *   history was read by a read sent after it began to wait: [Settled.decided];
     * - else it waits on.
     */
    fun settle(
        now: Long,
        feedOf: (String) -> String?,
        read: Map<String, Long> = emptyMap(),
        gone: Map<String, Long> = emptyMap(),
        flush: Flush = Flush.NONE,
    ): Settled {
        for ((feed, sentAt) in read) if (feedsGone[feed]?.let { it.sentAt < sentAt } == true) feedsGone.remove(feed)
        for ((feed, sentAt) in gone) {
            // Found gone again: it keeps its row. A feed read again, and then gone, starts a new one.
            val was = feedsGone.remove(feed)
            feedsGone[feed] = Gone(sentAt, was?.key, was?.count ?: 0)
        }
        feedsGone.values.removeAll { now - it.sentAt !in 0..keepMs }
        while (feedsGone.size > maxGone) feedsGone.remove(feedsGone.keys.first())
        val goneMarks = LinkedHashMap<String, MutableList<String>>()
        val decided = LinkedHashMap<String, String?>()
        for ((uid, wait) in waiting.entries.toList()) {
            val feed = feedOf(uid)
            val over = flush == Flush.ALL || (flush == Flush.DUE && now - wait.since >= WAIT_MS)
            when {
                feed != null && feed in feedsGone -> goneMarks.getOrPut(feed) { ArrayList() }.add(uid)
                feed == null || over || read[feed]?.let { it > wait.since } == true -> decided[uid] = wait.title
                else -> continue
            }
            waiting.remove(uid)
        }
        return Settled(goneMarks, decided)
    }

    /**
     * [went], my marks [settle] just found gone with [feed], join its FOR YOU row: the uid that keys the row, the first
     * mark that went since the feed was found gone, and how many went in all. One row a feed, however many settles.
     */
    fun row(
        feed: String,
        went: List<String>,
    ): Pair<String, Int> {
        val gone = feedsGone[feed] ?: return went.first() to went.size
        val key = gone.key ?: went.first().also { gone.key = it }
        gone.count += went.size
        return key to gone.count
    }

    companion object {
        /** How long a feed found gone is remembered: Data Sync may ask the user before it removes its marks. */
        const val GONE_KEEP_MS = 30 * 60_000L

        /** How long a removal waits for its feed's history: a history round and a little. */
        const val WAIT_MS = FeedPoll.POLL_MS + FeedPoll.INBOX_MS
    }
}
