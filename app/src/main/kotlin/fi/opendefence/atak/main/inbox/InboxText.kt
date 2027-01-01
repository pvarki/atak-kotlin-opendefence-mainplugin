package fi.opendefence.atak.main.inbox

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import com.atakmap.android.contact.Contacts
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Polyline
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.inbox.Author
import fi.opendefence.atak.main.core.inbox.Display
import fi.opendefence.atak.main.core.inbox.FeedEdit
import fi.opendefence.atak.main.core.inbox.FeedNames
import fi.opendefence.atak.main.core.inbox.InboxPost
import fi.opendefence.atak.main.core.inbox.InboxPrefs
import fi.opendefence.atak.main.core.inbox.Locator
import fi.opendefence.atak.main.core.inbox.MineKind
import fi.opendefence.atak.main.core.inbox.MineLine
import fi.opendefence.atak.main.core.inbox.MineNotice
import fi.opendefence.atak.main.core.inbox.Notice
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.inbox.ReceivedRow
import fi.opendefence.atak.main.core.inbox.Report
import fi.opendefence.atak.main.core.inbox.Row
import fi.opendefence.atak.main.core.inbox.Section
import fi.opendefence.atak.main.core.inbox.SeenEntry
import fi.opendefence.atak.main.core.inbox.ShapeGlyph
import fi.opendefence.atak.main.core.inbox.Sighting
import fi.opendefence.atak.main.core.inbox.Standing
import fi.opendefence.atak.main.core.inbox.Tone
import fi.opendefence.atak.main.core.inbox.Unread
import fi.opendefence.atak.main.core.inbox.Who
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.relevance.Freshness
import fi.opendefence.atak.main.core.relevance.freshness
import fi.opendefence.atak.main.core.send.ContentChange
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.SymbolSet
import fi.opendefence.atak.main.marker.AGING
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerLabels
import fi.opendefence.atak.main.marker.told
import fi.opendefence.atak.main.send.shown
import java.util.Locale
import com.atakmap.android.maps.Shape as MapShape
import fi.opendefence.atak.main.core.relevance.age as ageOf

// A Received row's caption: its source, then a full DTG on an earlier day.
internal const val RECEIVED_CAPTION_LINES = 2

/**
 * The Inbox's words and pictures, in the user's language, shared by the sheet, the card and the banner, and FOR YOU's
 * Remove from HQ too, which the sheet and the card both offer. Text from the
 * network (titles, feed names, callsigns) is untrusted: `:core`'s NetText refuses what it must not show, never
 * changing it (a post's title and line already at the boundary, InboxPost), and nothing is ever rendered as HTML.
 * Distances are always from me.
 */
internal class InboxText(
    private val context: Context,
    private val engine: MarkerEngine,
    private val feeds: FeedNames,
    /** How long an observation lives now, from the admin's stale hours. */
    private val lifetime: () -> Long,
) {
    private val labels = MarkerLabels(context)

    // ODMain's own language, as its strings give it: Finnish writes 1,4 km.
    private val locale: Locale = Locale.forLanguageTag(context.getString(R.string.handoff_language))

    // My marks whose delete Remove from HQ too sent to the role phones: their chip dims, here or anywhere else.
    private val told = HashSet<String>()

    fun title(s: Sighting): String = Display.title(s.title, labels.identity(s.identity ?: Identity.UNKNOWN), s.count)

    /**
     * A post's title: ODMain's own as it is, a source's after the source's label from ODMain's table, in ODMain's
     * language (`Drones: Bunker 2`), never a label from the post.
     */
    fun title(n: Notice): String {
        val label = InboxPost.label(n.post.source, locale.language == FINNISH) ?: return n.post.title
        return "$label: ${n.post.title}"
    }

    /**
     * The feed [name] as the Inbox shows it, or null when NetText refuses it: hidden or stacked characters, Latin mixed
     * with Cyrillic or Greek, or a lookalike of the admin's or Data Sync's feeds (`:core`'s FeedNames).
     */
    fun feed(name: String?): String? = feeds.shown(name, SystemClock.elapsedRealtime())

    /**
     * The mark's own symbol, the symbol table's picture of a line or an area, or else its identity's plain frame; a
     * plain drawing, route or map point, which has neither, its plain glyph ([glyph]).
     */
    fun icon(
        s: Sighting,
        size: Int,
    ): Drawable? {
        val drawn = s.sidc?.let { if (s.points.size == 1) symbol(it, size) else preview(it, size) }
        return drawn ?: s.identity?.let { symbol(MilSymbol(it, SymbolSet.LAND_UNIT, FRAME).sidc, size) }
            ?: glyph(s.cotType, s.closed, s.uid)
    }

    fun icon(
        n: Notice,
        size: Int,
    ): Drawable? = n.post.sidc?.let { symbol(it, size) }

    /**
     * A feed change's icon: the plain frame of the identity its CoT [type] gives, else its plain glyph, coloured as
     * the item [uid] is on the map ([glyph]).
     */
    fun frame(
        type: String?,
        size: Int,
        uid: String? = null,
    ): Drawable? =
        type?.let { Identity.fromCotType(it) }?.let { symbol(MilSymbol(it, SymbolSet.LAND_UNIT, FRAME).sidc, size) }
            ?: glyph(type, null, uid)

    /**
     * The plain glyph of an item of CoT [type] with no symbol ([ShapeGlyph]): a line, an area, [closed] where known,
     * else as the item [uid] is on the map, or a point; in the colour of its line or area on the map, else white. A new
     * picture each time.
     */
    fun glyph(
        type: String?,
        closed: Boolean?,
        uid: String?,
    ): Drawable? {
        val shape = shape(uid)
        val id =
            when (ShapeGlyph.of(type, closed ?: shape?.let { (it.style and Polyline.STYLE_CLOSED_MASK) != 0 }) ?: return null) {
                ShapeGlyph.LINE -> R.drawable.ic_shape_line
                ShapeGlyph.AREA -> R.drawable.ic_shape_area
                ShapeGlyph.POINT -> R.drawable.ic_shape_point
            }
        val glyph = context.getDrawable(id)?.mutate() ?: return null
        shape?.let { ShapeGlyph.colour(it.strokeColor) }?.let { glyph.setTint(it) }
        return glyph
    }

    /** The colour of the line or area [uid] on the map, where it is there and reads on the dark card ([ShapeGlyph]). */
    fun colour(uid: String?): Int? = shape(uid)?.let { ShapeGlyph.colour(it.strokeColor) }

    // The line or area [uid] on the map, if it is there.
    private fun shape(uid: String?): MapShape? = uid?.let { MapView.getMapView()?.rootGroup?.deepFindUID(it) } as? MapShape

    /** Whether the item [uid] is on the map now. */
    fun onMap(uid: String): Boolean = MapView.getMapView()?.rootGroup?.deepFindUID(uid) != null

    /** A row of Received's icon: its copy's symbol, else the frame its history's type gives. */
    fun icon(
        r: ReceivedRow,
        size: Int,
    ): Drawable? = r.item?.let { icon(it.sighting, size) } ?: frame(r.change?.change?.type, size, r.key)

    /** Any Inbox item's icon: a report's or a post's symbol, or Received's ([icon]); none for FOR YOU's notices. */
    fun icon(
        u: Unread,
        size: Int,
    ): Drawable? =
        when (u) {
            is Unread.Listed -> {
                when (val row = u.row) {
                    is Report -> icon(row.sighting, size)
                    is Notice -> icon(row, size)
                }
            }

            is Unread.Received -> {
                icon(u.row, size)
            }

            is Unread.ForYou -> {
                null
            }
        }

    /**
     * The APP-6 fill of [u]'s identity, as its symbol's frame has it: its copy's, else the one its history's CoT type
     * gives; null where neither tells, as for a drawing or a route.
     */
    fun fill(u: Unread): Int? {
        val identity =
            when (u) {
                is Unread.Listed -> {
                    (u.row as? Report)?.sighting?.identity
                }

                is Unread.Received -> {
                    val type =
                        u.row.change
                            ?.change
                            ?.type
                    u.row.item
                        ?.sighting
                        ?.identity ?: type?.let { Identity.fromCotType(it) }
                }

                is Unread.ForYou -> {
                    null
                }
            }
        return identity?.let(labels::colour)
    }

    /** A feed change's title: the item's callsign as TAK kept it, else its identity in words. */
    fun title(change: ContentChange): String = change.callsign ?: identity(change.type)

    /** What came directly, as the seen log holds it: its title, else its identity in words. */
    fun title(e: SeenEntry): String = e.title ?: identity(e.cotType)

    // The identity a CoT [type] gives, in words.
    private fun identity(type: String?): String = labels.identity(type?.let { Identity.fromCotType(it) } ?: Identity.UNKNOWN)

    private fun symbol(
        sidc: String,
        size: Int,
    ) = engine.icon(sidc, size)

    private fun preview(
        sidc: String,
        size: Int,
    ) = engine.preview(sidc, size)

    /** [metres] from me, or 'Here' on or inside it ([bearing] null); empty without a fix. */
    fun distance(
        metres: Double?,
        bearing: Int?,
    ): String {
        metres ?: return ""
        return if (bearing == null) context.getString(R.string.inbox_here) else Display.distance(metres, locale)
    }

    /** The arrow's angle on screen to [bearing] for the map's [rotation], or null when there is no arrow to draw. */
    fun arrow(
        bearing: Int?,
        rotation: Double,
    ): Float? = bearing?.let { Display.arrow(it, rotation).toFloat() }

    /** Puts in [item] the arrow to [bearing], turned as the map is, and [metres]: neither without a fix. */
    private fun place(
        item: Look.ItemRow,
        metres: Double?,
        bearing: Int?,
    ) {
        item.distance.text = distance(metres, bearing)
        val arrow = arrow(bearing, MapView.getMapView()?.mapRotation ?: 0.0)
        item.arrow.text = if (arrow == null) "" else ARROW
        item.arrow.rotation = arrow ?: 0f
    }

    /** How long it is from [time] to [now], as a mark's label tells it: `now`, `6 min`, `2 h`. For a duration, never for when. */
    fun lasted(
        time: Long,
        now: Long,
    ): String = told(context, ageOf(time, now))

    /**
     * A report's caption: what became of it, when, how far it moved, the sub-unit it is [near], who saw it and what it
     * does, a comma apart. Who saw it is its unit, or, given [by], the person who reported it and then their unit.
     */
    fun caption(
        r: Report,
        now: Long,
        orbat: Orbat,
        near: String? = null,
        feed: String? = null,
        by: Author? = null,
    ): String {
        val reporter = orbat.unit(r.sighting.reporterUnit)?.let(orbat::label)
        val seen = by?.let(::seenBy)
        val between =
            listOfNotNull(
                near?.let { context.getString(R.string.inbox_near, it) },
                seen ?: reporter?.let { context.getString(R.string.inbox_seen_by, it) },
                reporter.takeIf { seen != null },
            )
        // The feed a change notice named, a hint, last.
        return words(r, now, reporter, shown(r.time, now), between, feed).joinToString(SEPARATOR)
    }

    // A report's words, a comma apart in its caption: what became of it, its [time], if given, near the start (first for a
    // turned one, after Destroyed for a live one), and for a live one whether it is ageing and how far it moved, then
    // [between], its activity and [last].
    private fun words(
        r: Report,
        now: Long,
        reporter: String?,
        time: String?,
        between: List<String>,
        last: String?,
    ): List<String> {
        val s = r.sighting
        return when (r.standing) {
            Standing.REMOVED -> {
                listOf(removed(r.goneAt, now))
            }

            Standing.TURNED -> {
                listOfNotNull(time, turned(reporter))
            }

            Standing.LIVE -> {
                listOfNotNull(
                    context.getString(R.string.status_destroyed).takeIf { s.status == Status.DESTROYED },
                    time,
                    context.getString(R.string.inbox_ageing).takeIf { r.freshness == Freshness.AGING },
                    r.moved?.let { context.getString(R.string.inbox_moved, Display.distance(it, locale)) },
                ) + between + listOfNotNull(s.activity?.let(labels::activity), last)
            }
        }
    }

    // The person who reported a report, as [a] names them: 'seen by ALFA-2', 'published by HQ', or 'seen by you' for
    // this phone's own; null when no one is named.
    private fun seenBy(a: Author): String? =
        when (a.how) {
            Author.How.YOU -> context.getString(R.string.inbox_seen_by_you)
            Author.How.BY -> a.by?.name?.let { context.getString(R.string.inbox_seen_by, Display.ellipsised(it, MAX_CALLSIGN)) }
            Author.How.PUBLISHED_BY -> author(a, row = true)
            Author.How.NONE -> null
        }

    /** When a removed report or row went from the map, at [goneAt]: `removed 1405`. */
    fun removed(
        goneAt: Long?,
        now: Long,
    ): String = context.getString(R.string.inbox_removed_at, shown(goneAt ?: now, now))

    private fun turned(by: String?) =
        if (by == null) context.getString(R.string.inbox_turned) else context.getString(R.string.inbox_turned_by, by)

    /** Whether a report reads muted: ageing, stale, destroyed, removed or turned. */
    fun muted(r: Report): Boolean = r.freshness != Freshness.FRESH || r.sighting.status == Status.DESTROYED || r.standing != Standing.LIVE

    /** Whether a report's caption is amber: no longer on the map as an enemy. */
    fun amber(r: Report): Boolean = r.standing != Standing.LIVE

    /**
     * A post's caption: its source's line, where it stands and when. ODMain's own Fires row that has a line says only
     * the line (`Launched 301412BDEC2026`, `Lapsed`), never its state word besides; a family plugin's post with a line
     * still shows its state.
     */
    fun caption(
        n: Notice,
        now: Long,
    ): String {
        val standing = n.post.state?.takeIf { n.post.line == null || n.post.source != InboxPost.ODMAIN }
        val parts = listOfNotNull(n.post.line, standing?.let(::state), shown(n.since, now))
        // ODMain's sentence ends with a full stop: a space then, not the comma. A source's line is joined as it was.
        return if (n.post.source == InboxPost.ODMAIN) Display.joined(parts, SEPARATOR) else parts.joinToString(SEPARATOR)
    }

    /** The most lines [n]'s caption takes: ODMain's own sentence wraps, a source's line takes two. */
    fun captionLines(n: Notice): Int = if (n.post.source == InboxPost.ODMAIN) OWN_CAPTION_LINES else POST_CAPTION_LINES

    private fun state(state: RequestState): String =
        context.getString(
            when (state) {
                RequestState.SENT -> R.string.inbox_state_sent
                RequestState.RECEIVED -> R.string.inbox_state_received
                RequestState.ACCEPTED -> R.string.inbox_state_accepted
                RequestState.REJECTED -> R.string.inbox_state_rejected
                RequestState.DONE -> R.string.done
            },
        )

    /** ENEMY NEAR ME as a heading tells it, e.g. `2.5 km`. */
    fun radius(metres: Int): String = InboxPrefs.told(metres, locale)

    /** A section's heading; [unit] names my unit for its area. */
    fun heading(
        section: Section,
        radius: Int,
        unit: String?,
    ): String =
        when (section) {
            Section.FOR_YOU -> context.getString(R.string.inbox_for_you)
            Section.SENT -> context.getString(R.string.inbox_sent)
            Section.CLOSE -> context.getString(R.string.inbox_close)
            Section.NEAR -> context.getString(R.string.inbox_near_you, radius(radius))
            Section.AREA -> unit?.let { context.getString(R.string.inbox_area, it) } ?: context.getString(R.string.inbox_area_plain)
            Section.NO_FIX -> context.getString(R.string.inbox_reports)
            Section.OLDER -> context.getString(R.string.inbox_older_plain)
        }

    /**
     * Puts [row]'s words in [item], in place: never its dot or its place in a list. [feed] tags a report's caption, and
     * [by] names who reported it there. A removed report has no arrow or distance.
     */
    fun fill(
        item: Look.ItemRow,
        row: Row,
        now: Long,
        orbat: Orbat,
        near: String? = null,
        feed: String? = null,
        by: Author? = null,
    ) {
        when (row) {
            is Report -> {
                engine.look.setTone(item, Tone.NONE) // a row reused across a key collision drops a Notice's tone
                item.title.text = title(row.sighting)
                item.title.setTextColor(if (muted(row)) Look.MUTED else Color.WHITE)
                item.caption.text = caption(row, now, orbat, near, feed, by)
                item.caption.maxLines = 1
                item.caption.setTextColor(if (amber(row)) AGING else Look.MUTED)
                if (row.standing == Standing.REMOVED) place(item, null, null) else place(item, row.distance, row.bearing)
            }

            is Notice -> {
                item.title.text = title(row)
                item.caption.text = caption(row, now)
                item.caption.maxLines = captionLines(row)
                engine.look.setTone(item, row.post.tone)
            }
        }
    }

    /**
     * Puts Received's [r] in [item], in place: its title, who wrote it, the unit that reported it in [orbat], its source
     * and when, and the arrow and distance to it unless it was removed; muted when removed or when it has nothing to
     * show ([shows]), its title also when its observation is stale, as its map label says. Never its dot or its place in
     * a list. A row under a day heading takes the heading's time as [heading], so its times are HHMM on that day.
     */
    fun fill(
        item: Look.ItemRow,
        r: ReceivedRow,
        now: Long,
        orbat: Orbat,
        heading: Long = now,
    ) {
        val removed = r.edit == FeedEdit.REMOVED
        item.title.text = r.item?.let { title(it.sighting) } ?: r.change?.let { title(it.change) }.orEmpty()
        item.caption.maxLines = RECEIVED_CAPTION_LINES
        item.caption.text =
            if (removed) {
                removed(r, r.item?.goneAt ?: r.since, now, heading)
            } else {
                listOfNotNull(author(r.author, row = true), r.unit?.let(orbat::unit)?.let(orbat::label), source(r), shown(r.since, heading))
                    .joinToString(SEPARATOR)
            }
        if (removed) place(item, null, null) else place(item, r.distance, r.bearing)
        val muted = removed || !shows(r)
        item.view.alpha = if (muted) GONE else 1f
        item.title.setTextColor(if (muted || stale(r, now)) Look.MUTED else Color.WHITE)
    }

    /** Whether [r]'s observation is stale at [now], as its map label says: its row's title and its tile are muted. */
    fun stale(
        r: ReceivedRow,
        now: Long,
    ): Boolean = r.item?.sighting?.let { freshness(it.cotType, it.time, now, lifetime()) } == Freshness.STALE

    /** When [r]'s item was observed, as its card and tile state it: its copy's time, else its history's newest change. A row states [ReceivedRow.since]. */
    fun observed(r: ReceivedRow): Long = r.item?.sighting?.time ?: r.since

    /**
     * A removed row of [r]'s source, gone at [goneAt]: 'removed from RECON, 1405', else when, as [removed] says. A row
     * under a day heading takes the heading's time as [heading]: HHMM on its day, else the full DTG.
     */
    fun removed(
        r: ReceivedRow,
        goneAt: Long?,
        now: Long,
        heading: Long = now,
    ): String {
        val time = shown(goneAt ?: now, heading)
        return cut(r)?.let { listOf(context.getString(R.string.inbox_removed_from, it), time).joinToString(SEPARATOR) }
            ?: context.getString(R.string.inbox_removed_at, time)
    }

    /**
     * Puts Received's [r] in its card's [item], in place, as its row's [fill] does, but for the caption: where it came
     * from, what became of it and when, and when it was observed; 'not on your map' for what only my feeds' history holds.
     */
    fun card(
        item: Look.ItemRow,
        r: ReceivedRow,
        now: Long,
        orbat: Orbat,
    ) {
        fill(item, r, now, orbat)
        val removed = r.edit == FeedEdit.REMOVED
        val edited = if (removed) r.item?.goneAt ?: r.since else r.since
        val edit =
            when (r.edit) {
                FeedEdit.ADDED -> R.string.inbox_card_new
                FeedEdit.CHANGED -> R.string.inbox_card_changed
                FeedEdit.REMOVED -> R.string.inbox_card_removed
            }
        item.caption.text =
            listOfNotNull(
                source(r),
                context.getString(edit, shown(edited, now)),
                shown(observed(r), now).takeUnless { removed || it == shown(edited, now) },
                context.getString(R.string.inbox_card_not_on_map).takeUnless { removed || r.item != null || onMap(r.key) },
            ).joinToString(SEPARATOR)
    }

    /**
     * An item's status in the words its card uses, for a mark's details: a report's destroyed, ageing, moved and what it
     * does, or that it was removed or turned; a row of Received's removal, or that it is not on my map. Its time, source
     * and author are left to the details' own lines. Null when there is nothing to say.
     */
    fun status(
        u: Unread,
        now: Long,
        orbat: Orbat,
    ): String? {
        val words =
            when (u) {
                is Unread.Listed -> {
                    (u.row as? Report)?.let { r -> status(r, now, orbat) }.orEmpty()
                }

                is Unread.Received -> {
                    val r = u.row
                    when {
                        r.edit == FeedEdit.REMOVED -> listOf(removed(r, r.item?.goneAt ?: r.since, now))
                        r.item == null && !onMap(r.key) -> listOf(context.getString(R.string.inbox_card_not_on_map))
                        else -> emptyList()
                    }
                }

                is Unread.ForYou -> {
                    emptyList()
                }
            }
        return words.joinToString(SEPARATOR).ifEmpty { null }
    }

    // A report's status words, as its caption says them, without its time and who saw it.
    private fun status(
        r: Report,
        now: Long,
        orbat: Orbat,
    ): List<String> = words(r, now, orbat.unit(r.sighting.reporterUnit)?.let(orbat::label), null, emptyList(), null)

    /** Metres, as the Inbox shows them: "420 m", "1.4 km", "1,4 km" in Finnish. */
    fun metres(metres: Double): String = Display.distance(metres, locale)

    /** A range ring's distance, round: "500 m", "2 km", "1,5 km" in Finnish. */
    fun ring(metres: Double): String = Locator.label(metres, locale)

    /** Puts any Inbox item's words in [item], in place, as its row shows them. */
    fun fill(
        item: Look.ItemRow,
        u: Unread,
        now: Long,
        orbat: Orbat,
    ) = when (u) {
        is Unread.Listed -> fill(item, u.row, now, orbat)
        is Unread.Received -> fill(item, u.row, now, orbat)
        is Unread.ForYou -> fill(item, u.notice, now)
    }

    /** Whether a tap on [r] has something to show: its item on the map, or a place its history gives. */
    fun shows(r: ReceivedRow): Boolean = r.item != null || r.where != null || onMap(r.key)

    /** Where [r]'s card flies, and Locate pans, while its item is not on the map: the place its history last gave. */
    fun where(r: ReceivedRow): Point? = r.where.takeUnless { r.item != null || onMap(r.key) }

    /**
     * Where [r] came from: its feed, as NetText lets it show; else Direct when it came directly, or Feed alone when
     * NetText refused its feed's name: never Direct for a feed item.
     */
    fun source(r: ReceivedRow): String? =
        cut(r) ?: if (r.direct) context.getString(R.string.inbox_direct) else r.feed?.let { context.getString(R.string.inbox_feed) }

    // Its feed's name as NetText lets it show, cut short so a caption keeps its time: the timeline shows it whole.
    private fun cut(r: ReceivedRow): String? = feed(r.feed)?.let { Display.ellipsised(it, MAX_FEED) }

    /** Puts FOR YOU's [n] in [item], in place: what became of my mark, who did it and when. */
    fun fill(
        item: Look.ItemRow,
        n: MineNotice,
        now: Long,
    ) {
        item.title.text = mine(n)
        item.caption.text = listOfNotNull(by(n.by), shown(n.at, now)).joinToString(SEPARATOR)
        item.caption.maxLines = POST_CAPTION_LINES
    }

    /**
     * What became of my mark, in words: its name after its stamp, the feed, and the roles that keep it. A name or feed
     * NetText refuses is left out, and a sentence without a name says 'your mark' alone.
     */
    fun mine(n: MineNotice): String {
        val name = n.title
        val feed = feed(n.feed)
        if (n.kind == MineKind.FEED_GONE) {
            val res = context.resources
            return feed?.let { res.getQuantityString(R.plurals.inbox_mine_feed_gone, n.count, it, n.count) }
                ?: res.getQuantityString(R.plurals.inbox_mine_feed_gone_unnamed, n.count, n.count)
        }
        val line = MineLine.of(n, feed != null)
        val (named, unnamed) =
            when (line) {
                MineLine.CHANGED_IN -> R.string.inbox_mine_changed to R.string.inbox_mine_changed_unnamed
                MineLine.CHANGED -> R.string.inbox_mine_changed_plain to R.string.inbox_mine_changed_plain_unnamed
                MineLine.HERE_ONLY -> R.string.inbox_mine_here_only to R.string.inbox_mine_here_only_unnamed
                MineLine.REMOVED_BY_FEED -> R.string.inbox_mine_removed_by_feed to R.string.inbox_mine_removed_by_feed_unnamed
                MineLine.LEFT_IN -> R.string.inbox_mine_left_in to R.string.inbox_mine_left_in_unnamed
                MineLine.LEFT -> R.string.inbox_mine_left to R.string.inbox_mine_left_unnamed
            }
        // After the name: the roles that keep it, or the feed, which only the lines that name one have.
        val rest = if (line == MineLine.HERE_ONLY) n.roles.joinToString(", ") else feed
        return when {
            name != null && rest != null -> context.getString(named, name, rest)
            name != null -> context.getString(named, name)
            rest != null -> context.getString(unnamed, rest)
            else -> context.getString(unnamed)
        }
    }

    /**
     * Who, `by CP-1`, by the callsign ATAK knows for the device [uid], ellipsised; null when it knows none or NetText
     * refuses it. It names who changed, added or removed an item, never who placed it, so it takes a row's words: the
     * name alone in Finnish, never 'merkitsijä:'.
     */
    fun by(uid: String?): String? {
        val name =
            uid?.let { Contacts.getInstance()?.getContactByUuid(it)?.name }?.let { NetText.shown(it, Author.MAX_NAME) } ?: return null
        return context.getString(R.string.inbox_row_by, Display.ellipsised(name, MAX_CALLSIGN))
    }

    /**
     * Who wrote an item, `by ALFA-2` or `published by HQ`, ellipsised; null when that is not known. As a [row]'s caption
     * it takes the row's own words, shorter in Finnish so its source and time fit.
     */
    fun author(
        a: Author,
        row: Boolean = false,
    ): String? {
        val name = a.by?.name?.let { Display.ellipsised(it, MAX_CALLSIGN) } ?: return null
        return when (a.how) {
            Author.How.BY -> context.getString(if (row) R.string.inbox_row_by else R.string.by, name)
            Author.How.PUBLISHED_BY -> context.getString(if (row) R.string.inbox_row_published_by else R.string.inbox_published_by, name)
            Author.How.YOU, Author.How.NONE -> null
        }
    }

    /** Who wrote what came directly, `by ALFA-2`, as the seen log holds it, which keeps it short; null when not known. */
    fun author(e: SeenEntry): String? = e.author?.let { context.getString(R.string.by, it) }

    /**
     * Who wrote an item, as its card says it: by whom, published by whom or by you; its [unit]; then who sent it, who
     * first added it to its feed and who changed it last, when that is someone else ([Author]). Null when none is known.
     */
    fun byLine(
        a: Author,
        unit: String?,
    ): String? =
        listOfNotNull(
            if (a.how == Author.How.YOU) context.getString(R.string.by_you) else author(a),
            unit,
            named(R.string.inbox_sent_by, a.sentBy),
            named(R.string.inbox_added_by, a.addedBy),
            named(R.string.inbox_changed_by, a.changedBy),
        ).joinToString(SEPARATOR).ifEmpty { null }

    // [who] in [words], ellipsised; null when unknown.
    private fun named(
        words: Int,
        who: Who?,
    ): String? = who?.name?.let { context.getString(words, Display.ellipsised(it, MAX_CALLSIGN)) }

    /**
     * FOR YOU's Remove from HQ too for [n], a mark of mine removed here only that role phones keep: a tap, through
     * [guard], has [remove] send its delete to them, and once it went, this chip and any other for the mark dim and do
     * nothing. Null for another notice, or with nothing to send it.
     */
    fun removeChip(
        n: MineNotice,
        remove: ((String) -> Boolean)?,
        guard: (() -> Unit) -> () -> Unit,
    ): View? {
        val roles = n.roles.joinToString(", ")
        if (n.kind != MineKind.REMOVED_HERE_ONLY || remove == null || roles.isEmpty()) return null
        lateinit var chip: View
        val send = {
            if (n.uid !in told && remove(n.uid)) {
                told.add(n.uid)
                chip.alpha = DONE
            }
        }
        chip = engine.look.chip(context.getString(R.string.inbox_remove_roles_too, roles), guard(send), Look.Kind.DESTRUCTIVE)
        if (n.uid in told) chip.alpha = DONE
        return chip
    }

    /** The colour of a section's edge: a close enemy's red. */
    fun outline(section: Section): Int? = Look.RED.takeIf { section == Section.CLOSE }

    private companion object {
        const val FRAME = "000000" // a land unit with no entity: the identity's plain frame
        const val SEPARATOR = ", "
        const val FINNISH = "fi"
        const val ARROW = "↑"
        const val MAX_CALLSIGN = 32 // shown, ellipsised
        const val MAX_FEED = 16 // a feed's name in a caption, ellipsised
        const val GONE = 0.5f
        const val DONE = 0.35f
        const val OWN_CAPTION_LINES = 6 // 160 characters and a date-time group, at 14 sp on a 384 dp phone, then an ellipsis
        const val POST_CAPTION_LINES = 2 // a source's line, its state and a full date-time group
    }
}
