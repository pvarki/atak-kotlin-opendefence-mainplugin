package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.handoff.Echoed
import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.relevance.Freshness
import fi.opendefence.atak.main.core.relevance.distanceMeters
import fi.opendefence.atak.main.core.relevance.freshness
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status

/**
 * What is near me and in my unit's area: one row per enemy mark, in bands, with its read state, and the posts of
 * family plugins and ODMain's own requests. A single-threaded state machine: `:app` calls it on the map's thread. It
 * never sends anything; reading, opening and the read state stay on this device.
 */
class Inbox(
    /** The read state, restored from the local preference and kept up to date here. */
    private val read: ReadSet = ReadSet(),
) {
    private val reports = LinkedHashMap<String, Held>()

    // This device's own live reports no one else's copy has reached: no row, dot or alert, only the picture's count.
    private val own = LinkedHashMap<String, Report>()
    private val notices = LinkedHashMap<String, Posted>()
    private val windows = HashMap<String, Window>()
    private var seq = 0L
    private var fixed = false
    private var measured = 0L // when the last copy or tick was measured, which an [alert] that follows is about

    /** Reports refused for a bad uid or geometry, for the AUDIT count. */
    var refused: Int = 0
        private set

    /** Rows dropped over [MAX_ROWS], for the AUDIT count. */
    var dropped: Int = 0
        private set

    /** Posts and clears refused as forged since ODMain started, for the AUDIT count: without this start's nonce. */
    var forged: Int = 0
        private set

    // A report, where it was first seen here, when it last changed materially, to order rows of one moment, the
    // closest band this copy was read in, if it was, the copy it last changed at or my own, which the next copy is
    // measured against ([FeedInbox.material]), and when its band last raised an alert ([alerted]).
    private data class Held(
        val report: Report,
        val origin: Point,
        val seq: Long,
        val readIn: Band? = null,
        val baseline: Sighting = report.sighting,
        val alerted: Long? = null,
    )

    private data class Posted(
        val notice: Notice,
        val seq: Long,
    )

    private class Window(
        val start: Long,
    ) {
        var count = 0
    }

    fun has(key: String): Boolean = key in reports || key in notices

    /**
     * Takes in a copy of a map item: from an event, or when the Inbox is built from the map. [audit] is off for a copy
     * made on this device, as a drawing under way: only a copy that may come from elsewhere is counted as refused.
     */
    fun observe(
        s: Sighting,
        at: Situation,
        audit: Boolean = true,
    ): Change {
        fixed = at.me?.point?.valid == true
        measured = at.now
        if (!isUid(s.uid) || !s.shape.valid) {
            if (audit) refused++
            return Change.IGNORED
        }
        val held = reports[s.uid]
        if (held == null && s.mine) return own(s, at)
        own.remove(s.uid) // someone else's copy of a report only I had made: a row from now on, as anyone's
        val live = held?.takeIf { it.report.standing == Standing.LIVE }
        if (!s.enemy) {
            if (live == null) return Change.IGNORED
            put(live.copy(report = live.report.copy(sighting = s, unread = false, standing = Standing.TURNED, goneAt = at.now)))
            return Change.TURNED
        }
        if (s.status == Status.ANTICIPATED) return if (reports.remove(s.uid) != null) Change.SILENT else Change.IGNORED
        if (live != null && s.sameAs(live.report.sighting)) return Change.IGNORED
        if (s.mine) return mine(s, held, live, at)
        if (live != null) return update(live, s, at)
        val back = held?.takeIf { !FeedInbox.material(it.baseline, s) }
        if (held != null && back == null) read.forget(s.uid) // back on the map, changed
        return add(s, at, back)
    }

    // My own copy of a report someone else made: read, as I have it in hand; a mark only I reported is [own]'s.
    private fun mine(
        s: Sighting,
        held: Held?,
        live: Held?,
        at: Situation,
    ): Change {
        if (held == null) return Change.IGNORED
        read.add(s.uid, s.time)
        val report = measure(s, at, live?.report?.band, held.origin).copy(unread = false, since = held.report.since)
        put(held.copy(report = report, readIn = closest(held.readIn, report.band), baseline = s))
        return Change.SILENT
    }

    // A report only I made, measured and read: never a row, a dot or an alert, but the picture counts it ([pictured]).
    // It goes once it is not a present or destroyed enemy, or once it leaves the map.
    private fun own(
        s: Sighting,
        at: Situation,
    ): Change {
        if (!s.enemy || s.status == Status.ANTICIPATED) return if (own.remove(s.uid) != null) Change.SILENT else Change.IGNORED
        val old = own[s.uid]
        if (old != null && s.sameAs(old.sighting)) return Change.IGNORED
        own[s.uid] = measure(s, at, old?.band, s.points[0])
        while (own.size > MAX_ROWS) own.remove(own.keys.first())
        return Change.SILENT
    }

    // A new report, or one [back] on the map unchanged: read or not as it was, quiet, from its origin and baseline.
    private fun add(
        s: Sighting,
        at: Situation,
        back: Held? = null,
    ): Change {
        val origin = back?.origin ?: s.points[0]
        val report = measure(s, at, null, origin)
        // Stale on arrival is read and goes only to Older, or nowhere beyond every band; destroyed is read.
        val seen = s.uid in read
        val unread = report.freshness != Freshness.STALE && s.status != Status.DESTROYED && !seen
        put(Held(report.copy(unread = unread), origin, ++seq, report.band.takeIf { seen }, back?.baseline ?: s))
        trim()
        if (s.uid !in reports) return Change.IGNORED
        return if (unread && report.band != Band.OUT && back == null) Change.RAISED else Change.SILENT
    }

    // A flood (a reconnect sync, a buggy client, a captured device) never holds more than [MAX_ROWS]: removed and
    // turned rows go first, then read ones, then those outside every band, each oldest first.
    private fun trim() {
        while (reports.size > MAX_ROWS) {
            reports.remove(
                reports.values
                    .minWith(EVICT)
                    .report.key,
            )
            dropped++
        }
    }

    /**
     * Gone from the map: deleted here, by a remote delete or by ATAK's stale cleanup. The row stays [KEEP_GONE_MS],
     * amber and off the badge, and a tap still flies to its last point.
     */
    fun remove(
        uid: String,
        now: Long,
    ): Change {
        if (own.remove(uid) != null) return Change.SILENT
        val live = reports[uid]?.takeIf { it.report.standing == Standing.LIVE } ?: return Change.IGNORED
        put(live.copy(report = live.report.copy(unread = false, standing = Standing.REMOVED, goneAt = now)))
        return Change.REMOVED
    }

    /**
     * The map walk's end: every live report, and every report of my own, whose key is not in [seen] is gone from the map
     * without an event, so it is [remove]d at [now]. Returns each one's change, in the order [reports] and [own] list
     * them; a removed or turned row is not live and is left to [tick], whether seen or not.
     */
    fun removeUnseen(
        seen: Set<String>,
        now: Long,
    ): Map<String, Change> {
        val changes = LinkedHashMap<String, Change>()
        (reports() + own()).filter { it.standing == Standing.LIVE && it.key !in seen }.forEach { changes[it.key] = remove(it.key, now) }
        return changes
    }

    /**
     * The tick, the source of truth: measures every report again from where I am, ages it, and drops removed and turned
     * rows after [KEEP_GONE_MS] (or at once if the clock went back), destroyed ones once stale, and posts past their
     * lifetime (or more than a day ahead of it, if the clock went back). Returns the reports that came into a closer
     * band, as when I walk towards a known mark: each escalated, to alert on. Into CLOSE that is always news; into
     * another band only if it is closer than any this copy was read in, so a read report that leaves a band and comes
     * back, as I walk or change ENEMY NEAR ME, stays read and where it was.
     */
    fun tick(at: Situation): Map<String, Change> {
        fixed = at.me?.point?.valid == true
        measured = at.now
        notices.values.removeAll { at.now >= it.notice.expiresAt || it.notice.expiresAt - at.now > InboxPost.TTL_MAX_MS }
        own.values.toList().forEach { own[it.key] = measure(it.sighting, at, it.band, it.sighting.points[0]) }
        val changes = LinkedHashMap<String, Change>()
        for (held in reports.values.toList()) {
            val old = held.report
            if (old.standing != Standing.LIVE) {
                if (at.now - (old.goneAt ?: at.now) !in 0 until KEEP_GONE_MS) reports.remove(old.key)
                continue
            }
            val report = measure(old.sighting, at, old.band, held.origin).copy(unread = old.unread, since = old.since)
            val stale = report.freshness == Freshness.STALE
            val destroyed = old.sighting.status == Status.DESTROYED
            when {
                stale && destroyed -> {
                    reports.remove(old.key)
                }

                !stale && !destroyed && report.band.closerThan(old.band) && news(report.band, held.readIn) -> {
                    read.forget(old.key) // unread again after a restart too
                    put(held.copy(report = report.copy(unread = true, since = at.now), seq = ++seq, readIn = null))
                    changes[old.key] = Change.ESCALATED
                }

                else -> {
                    put(held.copy(report = report))
                }
            }
        }
        return changes
    }

    // A copy of a live report: unread again, on top, when it grew, changed materially ([FeedInbox.material]), or comes
    // fresh after it was held back stale, never read. A re-send, or a new name or description, stays read, whatever its time.
    private fun update(
        live: Held,
        s: Sighting,
        at: Situation,
    ): Change {
        val old = live.report
        val was = old.sighting
        val report = measure(s, at, old.band, live.origin).copy(unread = old.unread, since = old.since)
        if (s.status == Status.DESTROYED || report.freshness == Freshness.STALE) {
            put(live.copy(report = report.copy(unread = old.unread && s.status != Status.DESTROYED)))
            return Change.SILENT
        }
        val grew =
            report.band.closerThan(old.band) ||
                (was.identity == Identity.UNKNOWN && s.identity == Identity.HOSTILE) ||
                (was.activity != Activity.FIRING && s.activity == Activity.FIRING) ||
                (s.count ?: 1) > (was.count ?: 1) ||
                (s.echelon?.ordinal ?: 0) > (was.echelon?.ordinal ?: 0)
        val back = old.freshness == Freshness.STALE && s.uid !in read
        if (!grew && !back && !FeedInbox.material(live.baseline, s)) {
            put(live.copy(report = report))
            return Change.SILENT
        }
        read.forget(s.uid) // unread again after a restart too
        put(Held(report.copy(unread = true, since = at.now), live.origin, ++seq, alerted = live.alerted))
        return when {
            report.band == Band.OUT -> Change.SILENT
            grew -> Change.ESCALATED
            else -> Change.RESEEN
        }
    }

    // [s] measured from where I am, in the band its margins give after [previous]; read and as of its own time until
    // the caller says otherwise.
    private fun measure(
        s: Sighting,
        at: Situation,
        previous: Band?,
        origin: Point,
    ): Report {
        val me = at.me?.point?.takeIf { it.valid }
        val shape = s.shape
        val dMe = me?.let { gap(Shape(listOf(it)), shape) }
        val band = Band.band(dMe, at.area?.outside(shape), at.radius, previous)
        val moved = distanceMeters(origin.lat, origin.lon, s.points[0].lat, s.points[0].lon).takeIf { it > FeedInbox.MOVED_M }
        val freshness = freshness(s.time, at.now, at.lifetime)
        return Report(s, false, s.time, s.time, band, freshness, Standing.LIVE, dMe, me?.let { bearing(it, shape) }, moved, null)
    }

    private fun put(held: Held) {
        reports[held.report.key] = held
    }

    /**
     * Takes a post: ODMain's own, or a source's once its nonce is checked (the overload below). Its key is source:id,
     * so sources never collide. Quotas cap UI spam: [MAX_POSTS_PER_SOURCE] held per source, [MAX_SOURCES] sources, and
     * [MAX_POSTS_PER_SECOND] a second from each. A change of state or kind is unread once, and so is any change when
     * [answered]: a new answer to a request of mine, which may only change its line. The row is dated [now] when it is
     * new or unread once more, and keeps its date through a line alone; [at], when given, dates it instead, whichever
     * the change, as the time its words are about. Posts are never persisted.
     */
    fun post(
        p: Post,
        now: Long,
        answered: Boolean = false,
        at: Long? = null,
    ): Change {
        if (!rate(p.source, now)) return Change.IGNORED
        val old = notices[p.key]
        if (old == null) {
            val sources = notices.values.mapTo(HashSet()) { it.notice.post.source }
            if (p.source !in sources && sources.size >= MAX_SOURCES) return Change.IGNORED
            if (notices.values.count { it.notice.post.source == p.source } >= MAX_POSTS_PER_SOURCE) return Change.IGNORED
            notices[p.key] = Posted(Notice(p, true, at ?: now, now + p.ttlMs), ++seq)
            return Change.RAISED
        }
        if (old.notice.post == p) return Change.IGNORED
        if (answered || old.notice.post.state != p.state || old.notice.post.kind != p.kind) {
            notices[p.key] = Posted(Notice(p, true, at ?: now, now + p.ttlMs), ++seq)
            return Change.ESCALATED
        }
        notices[p.key] = old.copy(notice = old.notice.copy(post = p, since = at ?: old.notice.since, expiresAt = now + p.ttlMs))
        return Change.SILENT
    }

    /**
     * A source's post, after [InboxPost.parse], if it echoes this start's [nonce]: checked before any
     * quota, so a forged post takes no source's room or rate.
     */
    fun post(
        echoed: Echoed<Post>,
        nonce: String,
        now: Long,
    ): Change = if (forged(echoed.nonce, nonce)) Change.IGNORED else post(echoed.message, now)

    /** Its source closed the post [id]: it leaves the Inbox and the badge. */
    fun clear(
        source: String,
        id: String,
    ): Change = if (notices.remove("$source:$id") != null) Change.REMOVED else Change.IGNORED

    /** A source's clear, after [InboxPost.parseClear], if it echoes this start's [nonce]. */
    fun clear(
        echoed: Echoed<PostClear>,
        nonce: String,
    ): Change = if (forged(echoed.nonce, nonce)) Change.IGNORED else clear(echoed.message.source, echoed.message.id)

    private fun forged(
        echo: String?,
        nonce: String,
    ): Boolean {
        if (echo == nonce) return false
        forged++
        return true
    }

    // At most [MAX_POSTS_PER_SECOND] a second from one source, in at most [MAX_WINDOWS] windows at a time.
    private fun rate(
        source: String,
        now: Long,
    ): Boolean {
        windows.values.removeAll { now - it.start !in 0 until SECOND_MS }
        val window =
            windows[source] ?: Window(now).also {
                if (windows.size >= MAX_WINDOWS) return false
                windows[source] = it
            }
        return ++window.count <= MAX_POSTS_PER_SECOND
    }

    /** Marks [keys] read: tapped, or on screen for 1.5 s. Whether anything changed, so `:app` saves the read set. */
    fun markRead(keys: Collection<String>): Boolean {
        var changed = false
        for (key in keys) {
            val posted = notices[key]
            if (posted != null && posted.notice.unread) {
                notices[key] = posted.copy(notice = posted.notice.copy(unread = false))
                changed = true
            }
            val held = reports[key] ?: continue
            read.add(key, held.report.time)
            put(held.copy(report = held.report.copy(unread = false), readIn = closest(held.readIn, held.report.band)))
            if (held.report.unread) changed = true
        }
        return changed
    }

    /** The rows by section, top first, only sections with rows, each newest first. */
    fun rows(): Map<Section, List<Row>> =
        reports.values
            .mapNotNull { held -> section(held.report)?.let { Listed(it, held.report, held.seq) } }
            .plus(notices.values.map(::listed))
            .sortedWith(LISTED)
            .groupBy({ it.section }, { it.row })

    /** The row held for [key], of any band or state, or my own report: a tap on any row, the picture's too, flies to it. */
    fun find(key: String): Row? = reports[key]?.report ?: notices[key]?.notice ?: own[key]

    /** Every report held for a row, of any band or state, newest first. */
    fun reports(): List<Report> = reports.values.sortedWith(HELD).map { it.report }

    /** This device's own live reports no one else's copy has reached, read; never a row. */
    fun own(): List<Report> = own.values.toList()

    /** Whether [key] is one of [own]'s. */
    fun owns(key: String): Boolean = key in own

    /** What the picture counts from: [reports] and [own], newest first. */
    fun pictured(): List<Report> = (reports() + own.values).sortedByDescending { it.since }

    /** The keys of [pictured], in no order, as a copy. */
    fun pictureKeys(): Set<String> =
        HashSet<String>(reports.size + own.size).apply {
            addAll(reports.keys)
            addAll(own.keys)
        }

    /**
     * The keys of every row listed, Older's too: Received leaves these marks out, so each is listed once, in either
     * order. A mark already stale when it came is listed there only, read, or nowhere beyond every band; the strip and
     * the badge never count it.
     */
    fun listed(): Set<String> = keysIn { it != null }

    /**
     * The keys of the rows listed outside Older: a band's row reads its mark's copy in Received, which [✓ n] leaves to
     * it. An Older report is read from the start, so [✓ n] reads its copy.
     */
    fun listedOutsideOlder(): Set<String> = keysIn { it != null && it != Section.OLDER }

    /**
     * The keys of the live reports that are stale, read or not, whatever their band. Older lists each, none when it lies
     * beyond every band while I have a fix. The copies in Received of those that arrived stale are read too
     * ([AlertRouting.readStaleArrivals]), so a stale arrival never shows as new anywhere.
     */
    fun staleReports(): Set<String> =
        reports.values
            .map { it.report }
            .filter { it.standing == Standing.LIVE && it.freshness == Freshness.STALE }
            .mapTo(HashSet()) { it.key }

    private fun keysIn(wanted: (Section?) -> Boolean): Set<String> =
        reports.values
            .filter { wanted(section(it.report)) }
            .mapTo(HashSet()) { it.report.key }
            .apply { addAll(notices.keys) } // FOR YOU or SENT, never Older

    /**
     * The unread rows outside Older, in [rows]'s order, band by band and the later change first, as the alert banner
     * takes the first of them: not the order either [InboxOrder] lists them in. [UnreadOrder] sorts them for Next.
     */
    fun unread(): List<Row> =
        rows()
            .filterKeys { it != Section.OLDER }
            .values
            .flatten()
            .filter { it.unread }

    /** What the Inbox's toolbar badge counts of these rows ([BadgeCount]): unread reports, and posts that need me. */
    fun badged(): List<String> =
        reports.values.filter { onBadge(it.report) }.map { it.report.key } +
            notices.values.filter { it.notice.post.kind == PostKind.NEEDS }.map { it.notice.key }

    /** How many unread CLOSE reports there are: the start-up banner shows only if some are. */
    fun unreadClose(): Int = reports.values.count { onBadge(it.report) && it.report.band == Band.CLOSE }

    /**
     * The alert, if any, that [change] to [key] offers the [AlertGate]: a CLOSE report or an urgent post that needs me,
     * raised or escalated, or a report new near me or in my unit's area as the badge counts it (NEAR). A report that
     * only came into NEAR, as I walk or widen ENEMY NEAR ME, is not news, nor one Data Sync [caughtUp] after offline
     * time unless CLOSE. A report's alert is noted at the time [change] was measured, for [alerted].
     */
    fun alert(
        key: String,
        change: Change,
        caughtUp: Boolean = false,
    ): Level? {
        if (change != Change.RAISED && change != Change.ESCALATED) return null
        val notice = notices[key]?.notice
        if (notice != null) return Level.URGENT.takeIf { notice.unread && notice.post.kind == PostKind.NEEDS && notice.post.urgent }
        val held = reports[key]?.takeIf { onBadge(it.report) } ?: return null
        return when (held.report.band) {
            Band.CLOSE -> Level.CLOSE
            Band.NEAR, Band.AREA -> Level.NEAR.takeIf { change == Change.RAISED && !caughtUp }
            else -> null
        }?.also { put(held.copy(alerted = measured)) }
    }

    /**
     * When a band last raised an alert for [key]'s report, epoch milliseconds; null if none did. Received holds back its
     * own alert for a change this falls within ([FeedInbox.alert]): one alert per change.
     */
    fun alerted(key: String): Long? = reports[key]?.alerted

    private fun onBadge(r: Report): Boolean =
        r.unread &&
            r.standing == Standing.LIVE &&
            r.freshness != Freshness.STALE &&
            r.sighting.status != Status.DESTROYED &&
            (r.band == Band.CLOSE || r.band == Band.NEAR || r.band == Band.AREA)

    // Stale goes to Older, unless it lies outside every band while I have a fix; without a fix, CLOSE and NEAR pause
    // and every fresh report outside my unit's area is listed without distances.
    private fun section(r: Report): Section? =
        when {
            r.freshness == Freshness.STALE -> Section.OLDER.takeIf { r.band != Band.OUT || !fixed }
            !fixed && r.band != Band.AREA -> Section.NO_FIX
            r.band == Band.CLOSE -> Section.CLOSE
            r.band == Band.NEAR -> Section.NEAR
            r.band == Band.AREA -> Section.AREA
            else -> null
        }

    private fun listed(posted: Posted) =
        Listed(if (posted.notice.post.kind == PostKind.SENT) Section.SENT else Section.FOR_YOU, posted.notice, posted.seq)

    private class Listed(
        val section: Section,
        val row: Row,
        val seq: Long,
    )

    companion object {
        const val MAX_ROWS = 200

        /** How long a removed or turned row stays. */
        const val KEEP_GONE_MS = 10 * 60_000L
        const val MAX_POSTS_PER_SOURCE = 50
        const val MAX_SOURCES = 4
        const val MAX_POSTS_PER_SECOND = 10
        private const val SECOND_MS = 1_000L

        // Bounds the state a flood of source ids can leave behind.
        private const val MAX_WINDOWS = 16

        private val LISTED = compareBy<Listed> { it.section }.thenByDescending { it.row.since }.thenByDescending { it.seq }
        private val HELD = compareByDescending<Held> { it.report.since }.thenByDescending { it.seq }
        private val EVICT = compareBy<Held>({ keep(it.report) }, { it.report.since }, { it.seq })

        private fun closest(
            a: Band?,
            b: Band,
        ): Band = if (a == null || b.closerThan(a)) b else a

        // Whether coming into [band] is news for a copy read in [readIn], or never read.
        private fun news(
            band: Band,
            readIn: Band?,
        ): Boolean = band == Band.CLOSE || readIn == null || band.closerThan(readIn)

        // How much a row is worth keeping in a flood, least first.
        private fun keep(r: Report): Int =
            when {
                r.standing != Standing.LIVE -> 0
                !r.unread || r.freshness == Freshness.STALE -> 1
                r.band == Band.OUT -> 2
                else -> 3
            }
    }
}
