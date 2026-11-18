package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import com.atakmap.android.contact.Contacts
import com.atakmap.android.drawing.mapItems.DrawingShape
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Marker
import com.atakmap.android.maps.PointMapItem
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.inbox.Author
import fi.opendefence.atak.main.core.inbox.AuthorFacts
import fi.opendefence.atak.main.core.item.MetaKeys
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.relevance.Age
import fi.opendefence.atak.main.core.relevance.AgeUnit
import fi.opendefence.atak.main.core.relevance.LabelStatus
import fi.opendefence.atak.main.core.relevance.Priority
import fi.opendefence.atak.main.core.relevance.Summary
import fi.opendefence.atak.main.core.relevance.SummaryLine
import fi.opendefence.atak.main.core.relevance.Tone
import fi.opendefence.atak.main.core.relevance.age
import fi.opendefence.atak.main.core.relevance.freshness
import fi.opendefence.atak.main.core.relevance.lifetimeMs

/**
 * The second label line of each ODMain point and plain area, `<age> ago[, Stale], <status>[, <origin>]`, e.g.
 * `12 min ago, Local, sent to HQ by KILO-4`, through `:core`'s one composer, mine and others', on this device only and
 * never sent. Someone else's is by the author the Inbox resolves, or, when its copy names the roles
 * it was sent to in `__odmain r`, sent to them by the copy's sender; in one of my feeds, also added by whoever first
 * added it there, as the feed's history read it, when that is someone else, e.g. `by ALFA-2, added by CP-1`. A plain
 * area's label, e.g. a firing area's, is its centre marker's. An APP-6D area gets none:
 * ATAK hides that label once it draws the graphic, at the first camera move, so the line would vanish while the mark is
 * still not sent. A line or a route has no marker whose label could carry it (ATAK limit). So the card after Place is
 * the only NOT SENT cue a line, a route or an APP-6D area has. ATAK draws a label in one colour and one size, so the
 * whole label takes the line's colour: amber while a mark of mine is NOT SENT or someone else's is not known to be in
 * a feed (Local), grey once an observation is stale, when its label also gives way first on a crowded map, else white.
 * Enemy marks age visibly: hostile, unknown and neutral go stale after the lifetime the admin sets, a
 * day by default. ATAK has no supported way to fade the symbol itself, and keeps no summary across a restart, so the
 * lines go on again at start. Checked every half minute, and soon after my marks change, a feed notice comes, Data
 * Sync catches up or my feeds' history is read.
 */
internal class Summaries(
    private val context: Context,
) {
    private val tick =
        object : Runnable {
            override fun run() {
                update()
                MapView.getMapView()?.postDelayed(this, PERIOD_MS)
            }
        }

    // After my marks change: once the map holds the mark just placed.
    private val soon =
        object : Runnable {
            override fun run() = update()
        }

    private var settings: Settings? = null

    /** What the label of the mark of this uid says after its age: mine from my marks, someone else's from the feeds. */
    var status: (String) -> LabelStatus = NO_STATUS

    /** Whether the mark of this uid is mine: in my marks, or a uid this device sent. */
    var mine: (String) -> Boolean = NOT_MINE

    /** The name ODMain shows for this provider plugin while it offers, for a mark handed to it. */
    var provider: (String) -> String? = NO_PROVIDER

    /** The device uid that first added the mark of this uid to my feed of this name, as the feed's history read it. */
    var adder: (feed: String, uid: String) -> String? = NO_ADDER

    fun start(settings: Settings) {
        clear()
        this.settings = settings
        MapView.getMapView()?.post(tick)
    }

    /** My marks or a feed changed: the lines follow shortly. */
    fun refresh() {
        if (settings == null) return
        val map = MapView.getMapView() ?: return
        map.removeCallbacks(soon)
        map.postDelayed(soon, SOON_MS)
    }

    /**
     * Stops, and takes ODMain's lines off the marks again, handing their label priority back to ATAK. What it was given
     * is let go, so it keeps none of a stopped plugin alive, and a [refresh] after this puts no line back.
     */
    fun stop() {
        clear()
        settings = null
        status = NO_STATUS
        mine = NOT_MINE
        provider = NO_PROVIDER
        adder = NO_ADDER
    }

    private fun clear() {
        MapView.getMapView()?.removeCallbacks(tick)
        MapView.getMapView()?.removeCallbacks(soon)
        labels().forEach { (_, label) ->
            label.setSummary(null)
            label.setTextColor(Color.WHITE)
            label.setLabelPriority(null)
        }
    }

    private fun update() {
        val now = System.currentTimeMillis()
        val lifetime = lifetimeMs(settings?.staleHours() ?: return)
        for ((mark, label) in labels()) {
            val type = mark.type.orEmpty()
            val seen = mark.getMetaString(MetaKeys.SEEN, null)?.toLongOrNull()
            val since = Summary.since(seen, mark.getMetaLong(MetaKeys.UPDATED, 0L).takeIf { it > 0 })
            val state = freshness(type, since, now, lifetime)
            val status = status(mark.uid)
            val roles = mark.getMetaString(MetaKeys.ROLES, null)?.let(OdmainDetail::decodeRoles).orEmpty()
            val first = (status as? LabelStatus.InFeed)?.feed?.takeUnless { mine(mark.uid) }?.let { adder(it, mark.uid) }
            val facts = authorFacts(mark, mine(mark.uid), status is LabelStatus.InFeed, first)
            val line = Summary.of(status, state, type, Author.of(facts).byName, Author.sender(facts), roles, Author.adder(facts))
            apply(label, line, since?.let { age(it, now) })
        }
    }

    // [line] on [label], [age] old when known.
    private fun apply(
        label: Marker,
        line: SummaryLine,
        age: Age?,
    ) {
        val stale = context.getString(R.string.label_stale).takeIf { line.stale }
        val origin =
            when {
                line.by == null -> {
                    line.addedBy?.let { context.getString(R.string.label_added_by, it) }
                }

                line.sentTo.isNotEmpty() -> {
                    context.resources.getQuantityString(R.plurals.label_sent_by, line.sentTo.size, Summary.roles(line.sentTo), line.by)
                }

                line.addedBy != null -> {
                    context.getString(R.string.label_by_added_by, line.by, line.addedBy)
                }

                else -> {
                    context.getString(R.string.by, line.by)
                }
            }
        val text = listOfNotNull(age?.let { ago(it) }, stale, words(line.status), origin).joinToString(SEP)
        val colour =
            when (line.tone) {
                Tone.AMBER -> AGING
                Tone.GREY -> Look.MUTED
                Tone.WHITE -> Color.WHITE
            }
        val priority =
            when (line.priority) {
                Priority.LOW -> Marker.LabelPriority.Low
                Priority.STANDARD -> Marker.LabelPriority.Standard
                Priority.HIGH -> Marker.LabelPriority.High
            }
        if (label.summary != text) label.setSummary(text)
        if (label.textColor != colour) label.setTextColor(colour)
        if (label.labelPriority != priority) label.setLabelPriority(priority)
    }

    // `12 min ago`, or now.
    private fun ago(age: Age): String =
        if (age.now) context.getString(R.string.age_now) else context.getString(R.string.label_ago, told(context, age))

    // What the line says after the age.
    private fun words(status: LabelStatus): String =
        when (status) {
            LabelStatus.NotSent -> context.getString(R.string.not_sent)
            is LabelStatus.Roles -> context.getString(R.string.label_sent_to, Summary.roles(status.roles))
            is LabelStatus.InFeed -> feed(status.feed)
            is LabelStatus.Handed -> provider(status.provider) ?: context.getString(R.string.label_handed)
            is LabelStatus.Shared -> context.getString(R.string.label_shared, provider(status.provider) ?: status.provider)
            LabelStatus.Local -> context.getString(R.string.label_local)
        }

    // `Feed: RECON`, or a feed Data Sync's catch-up did not name.
    private fun feed(name: String?): String =
        name?.let { context.getString(R.string.label_feed, Summary.name(it)) } ?: context.getString(R.string.label_in_feed)

    // The points and plain areas ODMain drew, mine and others', each with the marker that draws its label.
    private fun labels(): List<Pair<MapItem, Marker>> =
        MapView
            .getMapView()
            ?.rootGroup
            ?.deepFindItems(MetaKeys.KIND, OdmainDetail.OBSERVATION)
            .orEmpty()
            .mapNotNull { item ->
                val plain = !item.hasMetaValue(MetaKeys.MILSYM)
                val label = item as? Marker ?: (item as? DrawingShape)?.takeIf { it.isClosed && plain }?.shapeMarker
                label?.let { item to it }
            }

    private companion object {
        const val PERIOD_MS = 30_000L
        const val SOON_MS = 500L
        const val SEP = ", "

        // What each callback says until it is given another, and again once stopped.
        val NO_STATUS: (String) -> LabelStatus = { LabelStatus.Local }
        val NOT_MINE: (String) -> Boolean = { false }
        val NO_PROVIDER: (String) -> String? = { null }
        val NO_ADDER: (String, String) -> String? = { _, _ -> null }
    }
}

/**
 * What the Inbox's author resolver needs of [item], [mine] or not, [fromFeed] or not, with the [firstAdder] of it to
 * its feed when known: every fact the sender's word, the contact names ATAK's. One reading for the map labels and the
 * Inbox's rows, so the two name the same author.
 */
internal fun authorFacts(
    item: MapItem,
    mine: Boolean,
    fromFeed: Boolean,
    firstAdder: String? = null,
): AuthorFacts {
    val parent = item.getMetaString(MetaKeys.AUTHOR, null)
    return AuthorFacts(
        point = item is PointMapItem,
        mine = mine,
        fromFeed = fromFeed,
        owner = item.getMetaString(MetaKeys.OWNER, null),
        parentUid = parent,
        parentCallsign = item.getMetaString(MetaKeys.AUTHOR_CALLSIGN, null),
        firstAdder = firstAdder,
        contacts = listOfNotNull(parent, firstAdder).mapNotNull { uid -> contactName(uid)?.let { uid to it } }.toMap(),
    )
}

// ATAK's name for the device [uid]: its contact's, or this device's own callsign.
private fun contactName(uid: String): String? =
    if (uid == MapView.getDeviceUid()) {
        MapView.getMapView()?.deviceCallsign
    } else {
        Contacts.getInstance()?.getContactByUuid(uid)?.name
    }

/** Amber: NOT SENT, on the card and as a mark's whole map label, Local as a map label, and what asks for a look. */
internal val AGING = Color.rgb(0xFF, 0xCC, 0x00)

/** [age] as a mark's label tells it, e.g. `22 min`. */
internal fun told(
    context: Context,
    age: Age,
): String {
    val count = age.count.toInt()
    val plural = { id: Int -> context.resources.getQuantityString(id, count, count) }
    return when (age.unit) {
        AgeUnit.MINUTES -> if (count < 1) context.getString(R.string.age_now) else plural(R.plurals.age_minutes)
        AgeUnit.HOURS -> plural(R.plurals.age_hours)
        AgeUnit.DAYS -> plural(R.plurals.age_days)
    }
}
