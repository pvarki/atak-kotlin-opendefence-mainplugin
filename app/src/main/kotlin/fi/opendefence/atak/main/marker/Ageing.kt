package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Marker
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.relevance.Age
import fi.opendefence.atak.main.core.relevance.AgeUnit
import fi.opendefence.atak.main.core.relevance.Freshness
import fi.opendefence.atak.main.core.relevance.age
import fi.opendefence.atak.main.core.relevance.ages
import fi.opendefence.atak.main.core.relevance.freshness
import fi.opendefence.atak.main.core.relevance.lifetimeMs

/**
 * Enemy marks age visibly (concept §5.1): an observation of someone else, hostile, unknown or neutral, carries its age
 * as a second label line, in steps as ATAK and air traffic control show age: white while fresh, amber while ageing (the second half of the stale time the admin sets, a day by default),
 * grey and "stale" after its lifetime, in minutes, hours or days, when its label also gives way first on a crowded map. ATAK has no supported way
 * to fade the symbol itself. Checked every half minute; on this device only, never sent.
 */
internal class Ageing(
    private val context: Context,
) {
    private val tick =
        object : Runnable {
            override fun run() {
                update()
                MapView.getMapView()?.postDelayed(this, PERIOD_MS)
            }
        }

    private var settings: Settings? = null

    fun start(settings: Settings) {
        stop()
        this.settings = settings
        MapView.getMapView()?.post(tick)
    }

    /** Stops, and takes ODMain's age lines off the marks again. */
    fun stop() {
        MapView.getMapView()?.removeCallbacks(tick)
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
            val seen = mark.getMetaString(SEEN, null)?.toLongOrNull() ?: continue
            val state = freshness(seen, now, lifetime)
            val told = told(context, age(seen, now))
            val text = if (state == Freshness.STALE) context.getString(R.string.age_stale, told) else told
            val colour =
                when (state) {
                    Freshness.FRESH -> Color.WHITE
                    Freshness.AGING -> AGING
                    Freshness.STALE -> GREY
                }
            if (mark.summary != text) mark.setSummary(text)
            if (mark.textColor != colour) mark.setTextColor(colour)
            val priority = if (state == Freshness.STALE) Marker.LabelPriority.Standard else Marker.LabelPriority.High
            if (mark.labelPriority != priority) mark.setLabelPriority(priority)
        }
    }

    // Someone else's observations that ODMain knows when were seen.
    private fun marks(): List<Marker> =
        MapView
            .getMapView()
            ?.rootGroup
            ?.deepFindItems(KIND, OBSERVATION)
            .orEmpty()
            .filterIsInstance<Marker>()
            .filter { ages(it.type) && it.hasMetaValue(SEEN) }

    private companion object {
        const val KIND = "odmain.k"
        const val OBSERVATION = "obs"
        const val SEEN = "odmain.local.seen"
        const val PERIOD_MS = 30_000L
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
