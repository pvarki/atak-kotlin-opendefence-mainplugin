package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Marker
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.relevance.Age
import fi.opendefence.atak.main.core.relevance.AgeUnit
import fi.opendefence.atak.main.core.relevance.LabelStatus
import fi.opendefence.atak.main.core.relevance.Priority
import fi.opendefence.atak.main.core.relevance.Summary
import fi.opendefence.atak.main.core.relevance.SummaryLine
import fi.opendefence.atak.main.core.relevance.Tone
import fi.opendefence.atak.main.core.relevance.age
import fi.opendefence.atak.main.core.relevance.ages
import fi.opendefence.atak.main.core.relevance.freshness
import fi.opendefence.atak.main.core.relevance.lifetimeMs

/**
 * Each ODMain point's second label line, `12 min ago · Feed RECON`, through `:core`'s one composer, mine and others',
 * on this device only and never sent (owner, 2026-10-18). ATAK draws a label in one colour and one size, so the whole
 * label takes the line's colour: amber while a mark of mine is NOT SENT, purple for someone else's not known to be in a
 * feed (LOCAL), grey once an observation is stale, when its label also gives way first on a crowded map, else white.
 * Enemy marks age visibly (concept §5.1): hostile, unknown and neutral go stale after the lifetime the admin sets, a
 * day by default. ATAK has no supported way to fade the symbol itself, and keeps no summary across a restart, so the
 * lines go on again at start. Checked every half minute, and soon after my marks change, a feed notice comes or Data
 * Sync catches up.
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
    var status: (String) -> LabelStatus = { LabelStatus.Local }

    /** The name ODMain shows for this provider plugin while it offers, for a mark handed to it. */
    var provider: (String) -> String? = { null }

    fun start(settings: Settings) {
        stop()
        this.settings = settings
        MapView.getMapView()?.post(tick)
    }

    /** My marks or a feed changed: the lines follow shortly. */
    fun refresh() {
        val map = MapView.getMapView() ?: return
        map.removeCallbacks(soon)
        map.postDelayed(soon, SOON_MS)
    }

    /** Stops, and takes ODMain's lines off the marks again, handing their label priority back to ATAK. */
    fun stop() {
        MapView.getMapView()?.removeCallbacks(tick)
        MapView.getMapView()?.removeCallbacks(soon)
        marks().forEach {
            it.setSummary(null)
            it.setTextColor(Color.WHITE)
            it.setLabelPriority(null)
        }
    }

    private fun update() {
        val now = System.currentTimeMillis()
        val lifetime = lifetimeMs(settings?.staleHours() ?: return)
        for (mark in marks()) {
            val uid = mark.uid
            val type = mark.type.orEmpty()
            val seen = mark.getMetaString(SEEN, null)?.toLongOrNull()
            val since = Summary.since(seen, mark.getMetaLong(UPDATED, 0L).takeIf { it > 0 })
            val state = since?.takeIf { ages(type) }?.let { freshness(it, now, lifetime) }
            apply(mark, Summary.of(status(uid), state, type), since?.let { age(it, now) })
        }
    }

    // [line] on [mark], [age] old when known.
    private fun apply(
        mark: Marker,
        line: SummaryLine,
        age: Age?,
    ) {
        val text = listOfNotNull(age?.let { ago(it) }, words(line.status)).joinToString(SEP)
        val colour =
            when (line.tone) {
                Tone.AMBER -> AGING
                Tone.PURPLE -> Look.LOCAL
                Tone.GREY -> GREY
                Tone.WHITE -> Color.WHITE
            }
        val priority =
            when (line.priority) {
                Priority.LOW -> Marker.LabelPriority.Low
                Priority.STANDARD -> Marker.LabelPriority.Standard
                Priority.HIGH -> Marker.LabelPriority.High
            }
        if (mark.summary != text) mark.setSummary(text)
        if (mark.textColor != colour) mark.setTextColor(colour)
        if (mark.labelPriority != priority) mark.setLabelPriority(priority)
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
            LabelStatus.Local -> context.getString(R.string.label_local)
        }

    // `Feed RECON`, or a feed Data Sync's catch-up did not name.
    private fun feed(name: String?): String =
        name?.let { context.getString(R.string.label_feed, Summary.feed(it)) } ?: context.getString(R.string.label_in_feed)

    // The points ODMain drew, mine and others'.
    private fun marks(): List<Marker> =
        MapView
            .getMapView()
            ?.rootGroup
            ?.deepFindItems(KIND, OBSERVATION)
            .orEmpty()
            .filterIsInstance<Marker>()

    private companion object {
        const val KIND = "odmain.k"
        const val OBSERVATION = "obs"
        const val SEEN = "odmain.local.seen"
        const val UPDATED = "lastUpdateTime" // ATAK's own: when it took the mark in
        const val PERIOD_MS = 30_000L
        const val SOON_MS = 500L
        const val SEP = " · "
        val GREY = Color.rgb(0x8E, 0x8E, 0x93)
    }
}

/** Amber: NOT SENT, on the card and as a mark's whole map label, and elsewhere what asks for a look. */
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
