package fi.opendefence.atak.main.core.inbox

/** One item of any kind the Inbox lists, as the NEW strip, the pill and the card's Next take it. Memory only. */
sealed interface Unread {
    val key: String

    /** Its last material change, epoch milliseconds: the newest goes first. */
    val since: Long

    /** An unread enemy in CLOSE: before any other, outlined in red. */
    val close: Boolean

    /** Gone from the map, its row greyed for a while: its card offers Back only, and its tile greys too. */
    val removed: Boolean

    /** The Inbox's own row: a report in a band, or a post. */
    data class Listed(
        val row: Row,
    ) : Unread {
        override val key: String get() = row.key
        override val since: Long get() = row.since
        override val close: Boolean get() = row is Report && row.unread && row.band == Band.CLOSE
        override val removed: Boolean get() = row is Report && row.standing == Standing.REMOVED

        override fun toString(): String = "Listed(close=$close)"
    }

    /** A row of Received: through a feed, directly, or from my feeds' history. */
    data class Received(
        val row: ReceivedRow,
    ) : Unread {
        override val key: String get() = row.key
        override val since: Long get() = row.since
        override val close: Boolean get() = false
        override val removed: Boolean get() = row.edit == FeedEdit.REMOVED

        override fun toString(): String = "Received($row)"
    }

    /** FOR YOU's notice about a mark of mine. */
    data class ForYou(
        val notice: MineNotice,
    ) : Unread {
        override val key: String get() = notice.uid
        override val since: Long get() = notice.at
        override val close: Boolean get() = false
        override val removed: Boolean get() = false

        override fun toString(): String = "ForYou(${notice.kind})"
    }
}

/**
 * The NEW strip (design §2.2): [count], the badge's number; the first [tiles] of what it counts; then the catch-up
 * fold's tile while [fold]; and [more], the rest, behind '+n' in the last place.
 */
data class Strip(
    val count: Int,
    val tiles: List<Unread>,
    val fold: Boolean,
    val more: Int,
)

/**
 * The order of what is unread across every kind (design §3.3): unread close enemies first, then the newest; ties keep
 * the Inbox's own order, then Received's, then FOR YOU's. The NEW strip and the badge take [badged]; the card's Next
 * and the pill take [unread]. Each key counts once: a band's row before Received's. Map thread only.
 */
object UnreadOrder {
    /** The most tiles the NEW strip shows, '+n' included. */
    const val TILES = 4

    /**
     * What the toolbar badge counts ([BadgeCount]), in order: the reports in a band and the posts that need me
     * ([Inbox.badged]), Received's unread rows no band lists, and FOR YOU's unread notices.
     */
    fun badged(
        inbox: Inbox,
        feeds: FeedInbox,
        received: List<ReceivedRow>,
    ): List<Unread> {
        val keys = inbox.badged().toSet()
        return order(
            inbox
                .rows()
                .values
                .flatten()
                .filter { it.key in keys },
            inbox,
            feeds,
            received,
        )
    }

    /**
     * Every unread item, in order: the Inbox's unread rows outside Older ([Inbox.unread]), information and my requests
     * too, Received's unread rows no band lists, and FOR YOU's unread notices. A post that needs me, once read, is not.
     */
    fun unread(
        inbox: Inbox,
        feeds: FeedInbox,
        received: List<ReceivedRow>,
    ): List<Unread> = order(inbox.unread(), inbox, feeds, received)

    /**
     * The NEW strip over [badged]'s [order], with the catch-up [fold]'s unit: all of them while they fit in [TILES], the
     * fold's last; else the first [TILES] less one and '+n', the rest of the badge's number.
     */
    fun strip(
        order: List<Unread>,
        fold: Boolean,
    ): Strip {
        val count = BadgeCount.count(order, fold)
        if (order.size + (if (fold) 1 else 0) <= TILES) return Strip(count, order, fold, 0)
        val tiles = order.take(TILES - 1)
        return Strip(count, tiles, false, count - tiles.size)
    }

    /**
     * The [strip] as filled, its tiles kept in place, with what the badge counts now, [badged] and the catch-up [fold]:
     * its number, the badge's, and '+n', what the badge counts that no tile shows.
     */
    fun recount(
        strip: Strip,
        badged: List<Unread>,
        fold: Boolean,
    ): Strip {
        val count = BadgeCount.count(badged, fold)
        if (strip.more == 0) return strip.copy(count = count)
        val tiled = strip.tiles.mapTo(HashSet()) { it.key }
        return strip.copy(count = count, more = count - badged.count { it.key in tiled })
    }

    /**
     * What the Inbox holds for [key], read or not, as [badged] and [unread] take it: a band's row or a post, else
     * Received's row, else FOR YOU's, else a report held outside every band or in Older.
     */
    fun find(
        key: String,
        inbox: Inbox,
        feeds: FeedInbox,
        received: List<ReceivedRow>,
    ): Unread? {
        val row = inbox.find(key)
        if (row != null && key in inbox.listed()) return Unread.Listed(row)
        return received.firstOrNull { it.key == key }?.let { Unread.Received(it) }
            ?: feeds.mine().firstOrNull { it.uid == key }?.let { Unread.ForYou(it) }
            ?: row?.let { Unread.Listed(it) }
    }

    /**
     * Each item the Inbox holds, read or not, of every kind, by key: a list as filled. Its time is the latest of its last
     * material changes as each list holds it, so an item that only moves between lists, e.g. a band's report gone stale
     * into Older with its row of Received, is not new.
     */
    fun filled(
        inbox: Inbox,
        feeds: FeedInbox,
        received: List<ReceivedRow>,
    ): Map<String, Long> {
        val filled = HashMap<String, Long>()
        val held =
            (inbox.reports() + inbox.rows().values.flatten()).map { it.key to it.since } +
                received.map { it.key to it.since } +
                feeds.mine().map { it.uid to it.at }
        for ((key, since) in held) filled[key] = maxOf(since, filled[key] ?: since)
        return filled
    }

    /** Of [unread], what is new since the list was [filled]: not held then, or changed materially since. */
    fun fresh(
        unread: List<Unread>,
        filled: Map<String, Long>,
    ): List<Unread> = unread.filter { u -> filled[u.key]?.let { u.since > it } ?: true }

    private fun order(
        rows: List<Row>,
        inbox: Inbox,
        feeds: FeedInbox,
        received: List<ReceivedRow>,
    ): List<Unread> {
        val listed = inbox.listed()
        val all =
            rows.map { Unread.Listed(it) } +
                received.filter { it.unread && it.key !in listed }.map { Unread.Received(it) } +
                feeds.mine().filter { it.unread }.map { Unread.ForYou(it) }
        return all.distinctBy { it.key }.sortedWith(ORDER)
    }

    private val ORDER = compareByDescending<Unread> { it.close }.thenByDescending { it.since }
}
