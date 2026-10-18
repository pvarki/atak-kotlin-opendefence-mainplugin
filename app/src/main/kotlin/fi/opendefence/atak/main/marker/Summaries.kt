package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Marker
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.relevance.Age
import fi.opendefence.atak.main.core.relevance.AgeUnit
import fi.opendefence.atak.main.core.relevance.LineKind
import fi.opendefence.atak.main.core.relevance.Summary
import fi.opendefence.atak.main.core.relevance.SummaryLine
import fi.opendefence.atak.main.core.relevance.Tone
import fi.opendefence.atak.main.core.relevance.age
import fi.opendefence.atak.main.core.relevance.ages
import fi.opendefence.atak.main.core.relevance.freshness
import fi.opendefence.atak.main.core.relevance.lifetimeMs

/**
 * Each ODMain mark's second label line, through `:core`'s one composer, on this device only and never sent. A mark of
 * mine not sent or not confirmed reads NOT SENT, in amber at high priority, until TAK confirms it arrived; ATAK may hide
 * the line on lines, areas and routes, which the pill covers. Enemy marks age visibly (concept §5.1): an observation,
 * hostile, unknown or neutral, carries its age, in steps as ATAK and air traffic control show age: white while fresh,
 * amber while ageing (the second half of the stale time the admin sets, a day by default), grey and "stale" after its
 * lifetime, in minutes, hours or days, when its label also gives way first on a crowded map. ATAK has no supported way
 * to fade the symbol itself, and keeps no summary across a restart, so the lines go on again at start. Checked every
 * half minute, and soon after my marks change.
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

    /** Whether the mark of this uid is mine and shows NOT SENT. */
    var notSent: (String) -> Boolean = { false }

    fun start(settings: Settings) {
        stop()
        this.settings = settings
        MapView.getMapView()?.post(tick)
    }

    /** My marks changed: the lines follow shortly. */
    fun refresh() {
        val map = MapView.getMapView() ?: return
        map.removeCallbacks(soon)
        map.postDelayed(soon, SOON_MS)
    }

    /** Stops, and takes ODMain's lines off the marks again. */
    fun stop() {
        MapView.getMapView()?.removeCallbacks(tick)
        MapView.getMapView()?.removeCallbacks(soon)
        marks().forEach {
            it.setSummary(null)
            it.setTextColor(Color.WHITE)
            it.setLabelPriority(Marker.LabelPriority.Standard)
        }
    }

    private fun update() {
        val now = System.currentTimeMillis()
        val lifetime = lifetimeMs(settings?.staleHours() ?: return)
        for (mark in marks()) {
            val seen = mark.getMetaString(SEEN, null)?.toLongOrNull()
            val state = seen?.takeIf { ages(mark.type) }?.let { freshness(it, now, lifetime) }
            apply(mark, Summary.of(notSent(mark.uid), state), seen?.let { told(context, age(it, now)) })
        }
    }

    // [line] on [mark], [told] its age; no line takes ODMain's off.
    private fun apply(
        mark: Marker,
        line: SummaryLine?,
        told: String?,
    ) {
        val text =
            when (line?.kind) {
                LineKind.NOT_SENT -> context.getString(R.string.not_sent)
                LineKind.AGE -> told
                LineKind.STALE -> told?.let { context.getString(R.string.age_stale, it) }
                null -> null
            }
        val colour =
            when (line?.tone) {
                Tone.AMBER -> AGING
                Tone.GREY -> GREY
                Tone.WHITE, null -> Color.WHITE
            }
        if (mark.summary != text) mark.setSummary(text)
        if (mark.textColor != colour) mark.setTextColor(colour)
        val priority = if (line?.high == true) Marker.LabelPriority.High else Marker.LabelPriority.Standard
        if (mark.labelPriority != priority) mark.setLabelPriority(priority)
    }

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
        const val PERIOD_MS = 30_000L
        const val SOON_MS = 500L
        val GREY = Color.rgb(0x8E, 0x8E, 0x93)
    }
}

/** An ageing mark's colour, amber, as air traffic control shows it. */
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
