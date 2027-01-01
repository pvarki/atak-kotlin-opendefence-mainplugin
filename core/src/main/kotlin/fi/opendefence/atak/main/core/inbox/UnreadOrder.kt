package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.relevance.Freshness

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

        /** A report gone stale, now in Older: its row is muted, and its tile with it. */
        val stale: Boolean get() = row is Report && row.freshness == Freshness.STALE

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
 * The NEW strip, taken once as the Inbox opens: its [tiles], then the catch-up fold's tile while [fold], then [more]
 * behind '+n' at [moreAt]; [keys], every item it stands for, its tiles' and those behind '+n'; [foldUnseen], whether
 * the catch-up fold held unseen items when last taken. Reading changes none of what it shows; only what arrives while
 * the Inbox is open does ([UnreadOrder.arrive]).
 */
data class Strip(
    val tiles: List<Unread>,
    val fold: Boolean,
    val more: Int,
    val keys: Set<String>,
    val foldUnseen: Boolean,
) {
    /** The place '+n' takes, counted from 0: the next after its tiles and the fold's. */
    val moreAt: Int get() = tiles.size + if (fold) 1 else 0

    /** Its number, 'New (n)': its tiles, the fold's and '+n', so the heading and the strip agree. */
    val count: Int get() = moreAt + more

    override fun toString(): String = "Strip(tiles=$tiles, fold=$fold, more=$more)"
}

/**
 * The order of what is unread across every kind: unread close enemies first, then the newest; ties keep
 * the Inbox's own order, then Received's, then FOR YOU's. The NEW strip and the badge take [badged]; the card's Next
 * and the pill take [unread]. Each key counts once: a band's row before Received's. Map thread only.
 */
object UnreadOrder {
    /** The most tiles the NEW strip shows, '+n' included. */
    const val TILES = 4

    /**
     * What the toolbar badge counts ([BadgeCount]), in order: the reports in a band and the posts that need me
     * ([Inbox.badged]), Received's unread rows no other row lists, and FOR YOU's unread notices.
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
     * too, Received's unread rows no other row lists, and FOR YOU's unread notices. A post that needs me, once read,
     * is not.
     */
    fun unread(
        inbox: Inbox,
        feeds: FeedInbox,
        received: List<ReceivedRow>,
    ): List<Unread> = order(inbox.unread(), inbox, feeds, received)

    /**
     * The unread copies in Received of Older's reports: Older lists the report, so [unread] leaves its copy out and the
     * Inbox shows it no dot, but All received does, and Mark all read reads it there too.
     */
    fun olderCopies(
        inbox: Inbox,
        received: List<ReceivedRow>,
    ): Set<String> {
        val outside = inbox.listedOutsideOlder()
        val listed = inbox.listed()
        return received.filter { it.unread && it.key in listed && it.key !in outside }.mapTo(HashSet()) { it.key }
    }

    /**
     * The NEW strip over [badged]'s [order], with the catch-up [fold]'s unit, as the Inbox opens: all of them while they
     * fit in [TILES], the fold's last; else the first [TILES] less one and '+n', the rest of the badge's number. Its
     * number is the badge's then.
     */
    fun strip(
        order: List<Unread>,
        fold: Boolean,
    ): Strip {
        val keys = order.mapTo(HashSet()) { it.key }
        if (order.size + (if (fold) 1 else 0) <= TILES) return Strip(order, fold, 0, keys, fold)
        val tiles = order.take(TILES - 1)
        return Strip(tiles, false, BadgeCount.count(order, fold) - tiles.size, keys, fold)
    }

    /**
     * The [strip] as the list is filled again while the Inbox is open: the one it opened with, or, while that stands for
     * nothing and so has no place on the list, one taken afresh over [badged] and the catch-up [fold].
     */
    fun refill(
        strip: Strip?,
        badged: List<Unread>,
        fold: Boolean,
    ): Strip = strip?.takeIf { it.count > 0 } ?: strip(badged, fold)

    /**
     * The [strip] with what arrived while the Inbox is open: of [badged], what it does not stand for yet and is new since
     * the list was [filled], and the catch-up [fold] each time it turns unseen, one unit as on the badge. Each goes
     * behind '+n', which takes the next free place, else the last, whose tile, or the fold's, goes behind it too; no
     * other tile moves, and its number grows with '+n', at most [BadgeCount.MAX]. One that stands for nothing stays so
     * ([refill]).
     */
    fun arrive(
        strip: Strip,
        badged: List<Unread>,
        fold: Boolean,
        filled: Map<String, Long>,
    ): Strip {
        if (strip.count == 0) return strip
        val arrived = fresh(badged.filter { it.key !in strip.keys }, filled)
        val units = arrived.size + if (fold && !strip.foldUnseen) 1 else 0
        val taken = if (fold == strip.foldUnseen) strip else strip.copy(foldUnseen = fold)
        if (units == 0) return taken
        val added = minOf(units, BadgeCount.MAX - strip.count)
        val grown = taken.copy(keys = strip.keys + arrived.map { it.key })
        return when {
            strip.more > 0 || strip.moreAt < TILES -> grown.copy(more = strip.more + added)
            strip.fold -> grown.copy(fold = false, more = 1 + added)
            else -> grown.copy(tiles = strip.tiles.dropLast(1), more = 1 + added)
        }
    }

    /**
     * What the Inbox holds for [key], read or not, as [badged] and [unread] take it: a row it lists, Older's too, or a
     * post, else Received's row, else FOR YOU's, else a report held outside every band.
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
     * into Older, with its copy in Received leaving that list, is not new.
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
