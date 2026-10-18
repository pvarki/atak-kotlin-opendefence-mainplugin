package fi.opendefence.atak.main.inbox

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.SystemClock
import com.atakmap.android.contact.Contacts
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.inbox.Author
import fi.opendefence.atak.main.core.inbox.Display
import fi.opendefence.atak.main.core.inbox.FeedNames
import fi.opendefence.atak.main.core.inbox.MineLine
import fi.opendefence.atak.main.core.inbox.MineNotice
import fi.opendefence.atak.main.core.inbox.Notice
import fi.opendefence.atak.main.core.inbox.Report
import fi.opendefence.atak.main.core.inbox.Row
import fi.opendefence.atak.main.core.inbox.Section
import fi.opendefence.atak.main.core.inbox.Sighting
import fi.opendefence.atak.main.core.inbox.Standing
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.relevance.AgeUnit
import fi.opendefence.atak.main.core.relevance.Freshness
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
import java.util.Locale
import fi.opendefence.atak.main.core.relevance.age as ageOf

/**
 * The Inbox's words and pictures, in the user's language, shared by the sheet, the card and the banner. Text from the
 * network (titles, feed names, callsigns) is untrusted: `:core`'s NetText refuses what it must not show, never
 * changing it (a post's title and line already at the boundary, InboxPost), and nothing is ever rendered as HTML.
 * Distances are always from me.
 */
internal class InboxText(
    private val context: Context,
    private val engine: MarkerEngine,
    private val feeds: FeedNames,
) {
    private val labels = MarkerLabels(context)

    // ODMain's own language, as its strings give it: Finnish writes 1,4 km.
    private val locale: Locale = Locale.forLanguageTag(context.getString(R.string.handoff_language))

    // Drawn icons by kind, size and code, the least used dropped first: drawing a symbol is slow, and a flood of
    // reports shares a handful of codes. Each view gets its own drawable of the shared picture.
    private val pictures = LinkedHashMap<String, Drawable.ConstantState?>(ICONS, LOAD, true)

    fun title(s: Sighting): String = Display.title(s.title, labels.identity(s.identity ?: Identity.UNKNOWN), s.count)

    /**
     * The feed [name] as the Inbox shows it, or null when NetText refuses it: hidden or stacked characters, Latin mixed
     * with Cyrillic or Greek, or a lookalike of the admin's or Data Sync's feeds (`:core`'s FeedNames).
     */
    fun feed(name: String?): String? = feeds.shown(name, SystemClock.elapsedRealtime())

    /** The mark's own symbol, the symbol table's picture of a line or an area, or else its identity's plain frame. */
    fun icon(
        s: Sighting,
        size: Int,
    ): Drawable? {
        val drawn = s.sidc?.let { if (s.points.size == 1) symbol(it, size) else preview(it, size) }
        return drawn ?: symbol(MilSymbol(s.identity ?: Identity.UNKNOWN, SymbolSet.LAND_UNIT, FRAME).sidc, size)
    }

    fun icon(
        n: Notice,
        size: Int,
    ): Drawable? = n.post.sidc?.let { symbol(it, size) }

    /** A feed change's icon: the plain frame of the identity its CoT [type] gives; none for a drawing or a route. */
    fun frame(
        type: String?,
        size: Int,
    ): Drawable? = type?.let { Identity.fromCotType(it) }?.let { symbol(MilSymbol(it, SymbolSet.LAND_UNIT, FRAME).sidc, size) }

    /** A feed change's title: the item's callsign as TAK kept it, else its identity in words. */
    fun title(change: ContentChange): String =
        change.callsign ?: labels.identity(change.type?.let { Identity.fromCotType(it) } ?: Identity.UNKNOWN)

    private fun symbol(
        sidc: String,
        size: Int,
    ) = cached("i$size|$sidc") { engine.icon(sidc, size) }

    private fun preview(
        sidc: String,
        size: Int,
    ) = cached("p$size|$sidc") { engine.preview(sidc, size) }

    // [key]'s picture, drawn once; a code too long for any symbol is drawn every time and never kept.
    private fun cached(
        key: String,
        draw: () -> Drawable?,
    ): Drawable? {
        if (key.length > MAX_KEY) return draw()
        if (!pictures.containsKey(key)) {
            pictures[key] = draw()?.constantState
            if (pictures.size > ICONS) pictures.remove(pictures.keys.first())
        }
        return pictures[key]?.newDrawable(context.resources)
    }

    /** Metres from me, or 'Here' on or inside it; empty without a fix. */
    fun distance(r: Report): String {
        val metres = r.distance ?: return ""
        return if (r.bearing == null) context.getString(R.string.inbox_here) else Display.distance(metres, locale)
    }

    /** The arrow's angle on screen for the map's [rotation], or null when there is no arrow to draw. */
    fun arrow(
        r: Report,
        rotation: Double,
    ): Float? = r.bearing?.let { Display.arrow(it, rotation).toFloat() }

    /** How old [time] is at [now], as a mark's label tells it: `now`, `6 min`, `2 h`. */
    fun age(
        time: Long,
        now: Long,
    ): String = told(context, ageOf(time, now))

    /**
     * A report's caption: what became of it, its age, how far it moved, the sub-unit it is [near], who saw it and what it
     * does, a dot apart.
     */
    fun caption(
        r: Report,
        now: Long,
        orbat: Orbat,
        near: String? = null,
        feed: String? = null,
    ): String {
        val s = r.sighting
        val reporter = orbat.unit(s.reporterUnit)?.let(orbat::label)
        val parts =
            when (r.standing) {
                Standing.REMOVED -> {
                    listOf(removed(r, now))
                }

                Standing.TURNED -> {
                    listOf(turned(reporter), age(r.time, now))
                }

                Standing.LIVE -> {
                    listOfNotNull(
                        context.getString(R.string.status_destroyed).takeIf { s.status == Status.DESTROYED },
                        age(r.time, now),
                        context.getString(R.string.inbox_ageing).takeIf { r.freshness == Freshness.AGING },
                        r.moved?.let { context.getString(R.string.inbox_moved, Display.distance(it, locale)) },
                        near?.let { context.getString(R.string.inbox_near, it) },
                        reporter?.let { context.getString(R.string.inbox_seen_by, it) },
                        s.activity?.let(labels::activity),
                        feed, // the feed a change notice named, a hint
                    )
                }
            }
        return parts.joinToString(SEPARATOR)
    }

    /** How long ago a removed report went from the map. */
    fun removed(
        r: Report,
        now: Long,
    ): String {
        val gone = ageOf(r.goneAt ?: now, now)
        if (gone.unit == AgeUnit.MINUTES && gone.count < 1) return context.getString(R.string.inbox_removed_now)
        return context.getString(R.string.inbox_removed_ago, told(context, gone))
    }

    private fun turned(by: String?) =
        if (by == null) context.getString(R.string.inbox_turned) else context.getString(R.string.inbox_turned_by, by)

    /** Whether a report reads muted: ageing, stale, destroyed, removed or turned. */
    fun muted(r: Report): Boolean = r.freshness != Freshness.FRESH || r.sighting.status == Status.DESTROYED || r.standing != Standing.LIVE

    /** Whether a report's caption is amber: no longer on the map as an enemy. */
    fun amber(r: Report): Boolean = r.standing != Standing.LIVE

    /** A post's caption: its source's line, where it stands and its age. */
    fun caption(
        n: Notice,
        now: Long,
    ): String = listOfNotNull(n.post.line, n.post.state?.let(::state), age(n.since, now)).joinToString(SEPARATOR)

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

    /** ENEMY NEAR ME as a heading tells it, e.g. `2 km`. */
    fun radius(metres: Int): String = context.getString(R.string.inbox_km, metres / METRES_PER_KM)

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

    /** Puts [row]'s words in [item], in place: never its dot or its place in a list. [feed] tags a report's caption. */
    fun fill(
        item: Look.ItemRow,
        row: Row,
        now: Long,
        orbat: Orbat,
        near: String? = null,
        feed: String? = null,
    ) {
        when (row) {
            is Report -> {
                item.title.text = title(row.sighting)
                item.title.setTextColor(if (muted(row)) Look.MUTED else Color.WHITE)
                item.caption.text = caption(row, now, orbat, near, feed)
                item.caption.setTextColor(if (amber(row)) AGING else Look.MUTED)
                item.distance.text = distance(row)
                val arrow = arrow(row, MapView.getMapView()?.mapRotation ?: 0.0)
                item.arrow.text = if (arrow == null) "" else ARROW
                item.arrow.rotation = arrow ?: 0f
            }

            is Notice -> {
                item.title.text = row.post.title
                item.caption.text = caption(row, now)
            }
        }
    }

    /**
     * What became of my mark, in words: its name after its stamp, the feed, and the roles that keep it. A name or feed
     * NetText refuses is left out, and a sentence without a name says 'your mark' alone.
     */
    fun mine(n: MineNotice): String {
        val name = n.title
        val feed = feed(n.feed)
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
     * refuses it.
     */
    fun by(uid: String?): String? {
        val name =
            uid?.let { Contacts.getInstance()?.getContactByUuid(it)?.name }?.let { NetText.shown(it, Author.MAX_NAME) } ?: return null
        return context.getString(R.string.by, Display.ellipsised(name, MAX_CALLSIGN))
    }

    /** The colour of a section's edge: a close enemy's red. */
    fun outline(section: Section): Int? = Look.RED.takeIf { section == Section.CLOSE }

    private companion object {
        const val FRAME = "000000" // a land unit with no entity: the identity's plain frame
        const val SEPARATOR = " · "
        const val METRES_PER_KM = 1_000
        const val ARROW = "↑"
        const val ICONS = 32
        const val LOAD = 0.75f
        const val MAX_KEY = 40 // a 30-digit code, its kind and size
        const val MAX_CALLSIGN = 32 // shown, ellipsised
    }
}
