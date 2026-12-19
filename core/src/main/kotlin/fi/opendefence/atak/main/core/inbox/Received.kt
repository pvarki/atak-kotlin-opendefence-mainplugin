package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.isThisDevice
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.FeedTags
import fi.opendefence.atak.main.core.send.HistoryRow
import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.math.abs

/** What a row of Received is, for All received's filter: an enemy (hostile or unknown), a friendly, or anything else. */
enum class ReceivedKind { ENEMY, FRIENDLY, OTHER }

/**
 * One row of Received: a mark someone else placed that reached this phone, directly or through a feed
 * on the map ([item]), or one that only my feeds' history holds ([change], its newest change, and [where], the newest
 * place that history gives). Memory only: [toString] holds no uid or name.
 */
data class ReceivedRow(
    val key: String,
    val kind: ReceivedKind,
    /** The ORBAT (order of battle) unit that reported it, as its copy says, when this phone's ORBAT has it; else one of the Others. */
    val unit: String?,
    /** Who wrote it ([Author.of]): for an item in a feed, whoever first added it there, as my feeds' history says. */
    val author: Author,
    /** The feed it is in, as the network names it; null when it came directly ([direct]) or no feed is named. */
    val feed: String?,
    val direct: Boolean,
    val edit: FeedEdit,
    /**
     * Its last material change, or its history's newest change, epoch milliseconds, a removal included: rows list newest
     * first by it, and state it as their time.
     */
    val since: Long,
    val unread: Boolean,
    /** Metres from me, 0 on or inside it; null without a fix, or for history with no place. */
    val distance: Double? = null,
    /** Degrees true from me to its nearest point; null without a fix or a place, or on or inside it. */
    val bearing: Int? = null,
    val item: FeedItem? = null,
    val change: HistoryRow? = null,
    val where: Point? = null,
) {
    override fun toString(): String = "ReceivedRow($kind, $edit, unread=$unread)"
}

/**
 * Received: every mark someone else placed that reached this phone, directly, through a feed on the
 * map, or through my feeds' history, newest first, at most [FeedInbox.MAX_ROWS]; its lines, with bursts folded; All
 * received's filters, day headings and [✓ n]. It reads what [FeedInbox] and [MyFeeds] hold and changes neither. Map
 * thread only.
 */
object Received {
    /** A burst: at least this many rows from one sender in one source ... */
    const val BURST_MIN = 4

    /** ... within this long of the newest of them. */
    const val BURST_MS = 10 * 60_000L

    /** The most unit chips shown before the last becomes "+n". */
    const val MAX_UNITS = 6

    /** The unit chip of the rows no unit known here reported; never an ORBAT unit's id, which is never empty. */
    const val OTHERS = ""

    /** How far back a row that only my feeds' history holds reaches: a day, though that history holds 7 days. */
    const val HISTORY_MS = 24 * 60 * 60_000L

    /**
     * Every row, newest first, at most [FeedInbox.MAX_ROWS]: [items], FeedInbox's live, removed and caught-up rows,
     * each in the feed [tags] names unless it came directly; then each item my feeds' [history] holds that [items] do
     * not, when it is a mark someone else placed ([Incoming], no device [contact] knows) that is still there: not
     * [mine], no [carrier] that `:app` found on its map (a fire request's or an answer's point, or a card a family
     * plugin hides), not first added by this device ([self]), its newest change in the [HISTORY_MS] before [now], epoch
     * milliseconds, and that change did not remove it, nor is its catch-up copy [waiting] for that history: no row shows
     * for it until the copy settles. A row's author is its copy's, with the first adder and last changer the history
     * knows, named by [contact], ATAK's contact name for a device uid; its unit one [known] to this phone's ORBAT; its
     * distance and bearing from [me]. Text is the network's, raw: the resolver and `:app` pass it through NetText.
     */
    fun rows(
        items: List<FeedItem>,
        history: List<FeedState>,
        tags: FeedTags,
        me: Point?,
        known: (String) -> Boolean,
        contact: (String) -> String?,
        mine: (String) -> Boolean,
        self: String?,
        now: Long,
        waiting: Set<String> = emptySet(),
        carrier: (String) -> Boolean = { false },
    ): List<ReceivedRow> {
        val changes = changes(history)
        val unread = HashSet<String>()
        for (state in history) state.timeline?.unread?.mapTo(unread) { it.change.uid }
        val from = me?.takeIf { it.valid }
        val held = items.mapTo(HashSet()) { it.key } + waiting
        val rows = items.mapTo(ArrayList()) { item(it, changes[it.key].orEmpty().map { (_, r) -> r }, tags, from, known, contact) }
        // Newest first, and no more than can show, so a long history asks ATAK's contacts little.
        var only = 0
        for ((uid, list) in changes.entries.sortedByDescending { e -> e.value.maxOf { it.second.serverTime } }) {
            if (only == FeedInbox.MAX_ROWS) break
            if (uid in held || mine(uid) || carrier(uid)) continue
            val sorted = list.sortedBy { it.second.serverTime }
            if (sorted.last().second.serverTime < now - HISTORY_MS) break // the rest are older still
            if (!heard(uid, sorted, contact, self)) continue
            rows.add(history(uid, sorted, uid in unread, from, contact, mine = false))
            only++
        }
        return rows.sortedByDescending { it.since }.take(FeedInbox.MAX_ROWS)
    }

    /**
     * The row of [uid] as my feeds' [history] holds it, for its card when no list has it: [mine], first added by this
     * device, a device's or removed by its newest change too; as [rows] measures and names it, but by you where it is
     * [mine] or this device ([self]) first added it. Null when no feed holds it, or it is a [carrier].
     */
    fun find(
        uid: String,
        history: List<FeedState>,
        me: Point?,
        contact: (String) -> String?,
        mine: (String) -> Boolean,
        self: String?,
        carrier: (String) -> Boolean = { false },
    ): ReceivedRow? {
        if (carrier(uid)) return null
        val changes =
            history.flatMap { state ->
                state.timeline
                    ?.rows
                    .orEmpty()
                    .filter { it.change.uid == uid }
                    .map { state.feed.name to it }
            }
        if (changes.isEmpty()) return null
        val unread = history.any { state -> state.timeline?.unread?.any { it.change.uid == uid } == true }
        val sorted = changes.sortedBy { it.second.serverTime }
        return history(uid, sorted, unread, me?.takeIf { it.valid }, contact, own(uid, sorted, mine, self))
    }

    /**
     * Who added each item, as the Inbox gives it, to look up many at once, e.g. for a Timelines build: its row of
     * [received]'s author, else the author of the row [find] gives an item my feeds' [history] holds, named by
     * [contact], [mine] and [self] as there. One pass over the history's rows; each item's author is worked out once,
     * when first asked.
     */
    fun authors(
        received: List<ReceivedRow>,
        history: List<FeedState>,
        contact: (String) -> String?,
        mine: (String) -> Boolean,
        self: String?,
    ): (String) -> Author? {
        val rows = HashMap<String, Author>()
        for (row in received) rows.getOrPut(row.key) { row.author }
        val changes = changes(history)
        val found = HashMap<String, Author>()
        return { uid ->
            rows[uid] ?: changes[uid]?.let { list ->
                found.getOrPut(uid) {
                    val sorted = list.sortedBy { it.second.serverTime }
                    Author.of(facts(sorted, contact, own(uid, sorted, mine, self)))
                }
            }
        }
    }

    // Every feed's changes in [history], by uid, each with its feed's name, in the feeds' order.
    private fun changes(history: List<FeedState>): Map<String, List<Pair<String, HistoryRow>>> {
        val changes = HashMap<String, MutableList<Pair<String, HistoryRow>>>()
        for (state in history) {
            state.timeline?.rows?.forEach { changes.getOrPut(it.change.uid) { ArrayList() }.add(state.feed.name to it) }
        }
        return changes
    }

    /**
     * What [✓ n] reads of [rows]: those [unread] says are, but never an enemy a band [listed], which its
     * band row reads.
     */
    fun toMark(
        rows: List<ReceivedRow>,
        listed: Set<String>,
        unread: (ReceivedRow) -> Boolean,
    ): List<ReceivedRow> = rows.filter { unread(it) && it.key !in listed }

    /**
     * [rows], newest first, as the lists show them: [BURST_MIN] or more from one sender in one source within
     * [BURST_MS] of the newest are one line, where the newest was, unless that source has a close enemy ([close])
     * within [BURST_MS] of it; any other row is a line of its own. A row with no sender named is never in
     * a burst. The enemy marks the Inbox [listed] in a band are left out, after the close ones kept their source's rows
     * apart, so the Inbox and All received follow one rule.
     */
    fun lines(
        rows: List<ReceivedRow>,
        close: Set<String>,
        listed: Set<String> = emptySet(),
    ): List<List<ReceivedRow>> {
        val sources = rows.filter { source(it) != null }.groupBy(::source)
        val place = HashMap<String, Int>() // a row's place in its source's rows
        sources.values.forEach { list -> list.forEachIndexed { i, r -> place[r.key] = i } }
        val taken = HashSet<String>()
        val lines = ArrayList<List<ReceivedRow>>()
        for (row in rows) {
            if (row.key in taken || row.key in listed) continue
            // Its source's rows from this one on, all untaken: a burst only ever takes rows after the one it starts at.
            val list = sources[source(row)].orEmpty()
            val run =
                list
                    .subList(place[row.key] ?: list.size, list.size)
                    .takeWhile { row.since - it.since <= BURST_MS }
                    .filter { it.key !in listed }
            // A close enemy of the source within the 10 min, newer or older, keeps each of its rows on its own.
            val calm = list.none { it.key in close && abs(it.since - row.since) <= BURST_MS }
            val line = if (run.size >= BURST_MIN && calm) run else listOf(row)
            line.mapTo(taken) { it.key }
            lines.add(line)
        }
        return lines
    }

    /**
     * When the marks of a line's [rows], each as Received last held it, were all removed: the last removal, the line
     * then read and greyed as a removed row is; null while any is not.
     */
    fun removedAt(rows: List<ReceivedRow>): Long? =
        rows.takeIf { it.isNotEmpty() && it.all { r -> r.edit == FeedEdit.REMOVED } }?.maxOf { it.item?.goneAt ?: it.since }

    /** The unit chips over [rows]: each reporting unit, by its newest row, then [OTHERS] when a row has no known unit. */
    fun units(rows: List<ReceivedRow>): List<String> {
        val units = rows.mapNotNull { it.unit }.distinct()
        return if (rows.any { it.unit == null }) units + OTHERS else units
    }

    /** The rows of [kind], or of every kind for null, reported by [unit] ([OTHERS] too), or by any for null. */
    fun filter(
        rows: List<ReceivedRow>,
        kind: ReceivedKind?,
        unit: String?,
    ): List<ReceivedRow> = rows.filter { (kind == null || it.kind == kind) && (unit == null || (it.unit ?: OTHERS) == unit) }

    /**
     * [lines], newest first, under the day of the newest row of each, by the day's start, epoch milliseconds: the
     * newest day first. [clock] is the phone's, spanning the rows, so each day is the phone's own at that time, across
     * a summer-time change too.
     */
    fun days(
        lines: List<List<ReceivedRow>>,
        clock: LocalClock,
    ): Map<Long, List<List<ReceivedRow>>> = lines.groupBy { clock.start(it.first().since, TimelineHours.DAY_MS) }

    // Who sent a row, and through which feed or directly: a burst's rows share one.
    private data class Source(
        val sender: String,
        val feed: String?,
        val direct: Boolean,
    )

    // A row's source, for a burst; none when no sender is named.
    private fun source(row: ReceivedRow): Source? =
        row.author.by
            ?.name
            ?.let { Source(it, row.feed, row.direct) }

    // [item]'s row, its author's first adder and last changer from its feeds' [changes].
    private fun item(
        item: FeedItem,
        changes: List<HistoryRow>,
        tags: FeedTags,
        me: Point?,
        known: (String) -> Boolean,
        contact: (String) -> String?,
    ): ReceivedRow {
        val s = item.sighting
        val first =
            changes
                .filter { it.change.kind == ContentKind.ADDED }
                .minByOrNull { it.serverTime }
                ?.change
                ?.creator
        val last = changes.maxByOrNull { it.serverTime }?.change?.creator
        val author =
            item.facts?.let { f ->
                Author.of(
                    f.copy(
                        fromFeed = !item.direct,
                        firstAdder = first,
                        lastChanger = last,
                        contacts = f.contacts + named(listOfNotNull(first, last), contact),
                    ),
                )
            } ?: Author(Author.How.NONE)
        return ReceivedRow(
            key = item.key,
            kind = kind(s.identity),
            unit = s.reporterUnit?.takeIf(known),
            author = author,
            feed = tags.rowFeed(item.key).takeUnless { item.direct },
            direct = item.direct,
            edit = item.edit,
            since = item.goneAt ?: item.since, // a removal is its last change, as the history's newest change is
            unread = item.unread,
            distance = me?.let { gap(Shape(listOf(it)), s.shape) },
            bearing = me?.let { bearing(it, s.shape) },
            item = item,
        )
    }

    // Whether [uid], which only my feeds' history holds, as its [changes] oldest first, each with its feed, is a mark
    // someone else placed that is still there: its newest change did not remove it, this device ([self]) did not first
    // add it, its type is a mark's ([Incoming]; history has no `how`), and it is no device ATAK's [contact]s know.
    private fun heard(
        uid: String,
        changes: List<Pair<String, HistoryRow>>,
        contact: (String) -> String?,
        self: String?,
    ): Boolean {
        if (changes
                .last()
                .second.change.kind == ContentKind.REMOVED
        ) {
            return false
        }
        val type = type(changes)
        return !isThisDevice(first(changes), self) && type != null && Incoming.isMark(type, null) && contact(uid) == null
    }

    // The newest type its [changes] gave: a later change whose type failed its check never makes an enemy Other.
    private fun type(changes: List<Pair<String, HistoryRow>>): String? =
        changes
            .lastOrNull { it.second.change.type != null }
            ?.second
            ?.change
            ?.type

    // Whether [uid], as its [changes] oldest first, each with its feed, show it, is one of mine: [mine], or first added
    // by this device ([self]), as its feed's timeline counts a change this device made as read.
    private fun own(
        uid: String,
        changes: List<Pair<String, HistoryRow>>,
        mine: (String) -> Boolean,
        self: String?,
    ): Boolean = mine(uid) || isThisDevice(first(changes), self)

    // Who first added it, of [changes] oldest first; none when they hold only its removal.
    private fun first(changes: List<Pair<String, HistoryRow>>): String? =
        changes
            .firstOrNull { it.second.change.kind == ContentKind.ADDED }
            ?.second
            ?.change
            ?.creator

    // The row of [uid] as my feeds' history holds it, [mine] or not: [changes] oldest first, each with its feed.
    private fun history(
        uid: String,
        changes: List<Pair<String, HistoryRow>>,
        unread: Boolean,
        me: Point?,
        contact: (String) -> String?,
        mine: Boolean,
    ): ReceivedRow {
        val (feed, newest) = changes.last()
        val type = type(changes).orEmpty()
        val where = changes.lastOrNull { it.second.where != null }?.second?.where
        val shape = where?.let { Shape(listOf(it)) }
        // Changed when it was added again since its last removal, as its feed's timeline says it.
        val again = changes.size - changes.indexOfLast { it.second.change.kind == ContentKind.REMOVED } > 2
        val edit =
            when {
                newest.change.kind == ContentKind.REMOVED -> FeedEdit.REMOVED
                again -> FeedEdit.CHANGED
                else -> FeedEdit.ADDED
            }
        return ReceivedRow(
            key = uid,
            kind = kind(Identity.fromCotType(type)),
            unit = null,
            author = Author.of(facts(changes, contact, mine)),
            feed = feed,
            direct = false,
            edit = edit,
            since = newest.serverTime,
            unread = unread && edit != FeedEdit.REMOVED,
            distance = shape?.let { s -> me?.let { gap(Shape(listOf(it)), s) } },
            bearing = shape?.let { s -> me?.let { bearing(it, s) } },
            change = newest,
            where = where,
        )
    }

    // What the author of an item only my feeds' history holds is told, by its [changes] oldest first, each with its feed:
    // [mine] or not, who first added it and changed it last, named by [contact].
    private fun facts(
        changes: List<Pair<String, HistoryRow>>,
        contact: (String) -> String?,
        mine: Boolean,
    ): AuthorFacts {
        val first = first(changes)
        val last =
            changes
                .last()
                .second.change.creator
        val type = type(changes).orEmpty()
        return AuthorFacts(
            point = !(type.startsWith("u-d-") || type == "b-m-r"),
            mine = mine,
            fromFeed = true,
            firstAdder = first,
            lastChanger = last,
            contacts = named(listOfNotNull(first, last), contact),
        )
    }

    private fun named(
        uids: List<String>,
        contact: (String) -> String?,
    ): Map<String, String> = uids.mapNotNull { uid -> contact(uid)?.let { uid to it } }.toMap()

    private fun kind(identity: Identity?): ReceivedKind =
        when (identity) {
            Identity.HOSTILE, Identity.UNKNOWN -> ReceivedKind.ENEMY
            Identity.FRIEND -> ReceivedKind.FRIENDLY
            Identity.NEUTRAL, null -> ReceivedKind.OTHER
        }
}
