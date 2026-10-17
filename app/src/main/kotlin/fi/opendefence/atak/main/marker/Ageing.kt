package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Marker
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.relevance.Age
import fi.opendefence.atak.main.core.relevance.AgeUnit
import fi.opendefence.atak.main.core.relevance.ENEMY_OBSERVATION_LIFETIME_MS
import fi.opendefence.atak.main.core.relevance.Freshness
import fi.opendefence.atak.main.core.relevance.age
import fi.opendefence.atak.main.core.relevance.ages
import fi.opendefence.atak.main.core.relevance.freshness

/**
 * Enemy marks age visibly (concept §5.1): an observation of someone else, hostile, unknown or neutral, carries its age
 * as a second label line, in steps as ATAK and air traffic control show age: white while fresh, amber while ageing,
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

    fun start() {
        stop()
        MapView.getMapView()?.post(tick)
    }

    /** Stops, and takes ODMain's age lines off the marks again. */
    fun stop() {
        MapView.getMapView()?.removeCallbacks(tick)
        marks().forEach {
            it.setSummary(null)
            it.setTextColor(Color.WHITE)
        }
    }

    private fun update() {
        val now = System.currentTimeMillis()
        for (mark in marks()) {
            val seen = mark.getMetaString(SEEN, null)?.toLongOrNull() ?: continue
            val state = freshness(seen, now, ENEMY_OBSERVATION_LIFETIME_MS)
            val told = told(age(seen, now))
            val text = if (state == Freshness.STALE) context.getString(R.string.age_stale, told) else told
            val colour =
                when (state) {
                    Freshness.FRESH -> Color.WHITE
                    Freshness.AGING -> AMBER
                    Freshness.STALE -> GREY
                }
            if (mark.summary != text) mark.setSummary(text)
            if (mark.textColor != colour) mark.setTextColor(colour)
            val priority = if (state == Freshness.STALE) Marker.LabelPriority.Low else Marker.LabelPriority.High
            if (mark.labelPriority != priority) mark.setLabelPriority(priority)
        }
    }

    private fun told(age: Age): String {
        val count = age.count.toInt()
        return when (age.unit) {
            AgeUnit.MINUTES -> if (count < 1) context.getString(R.string.age_now) else plural(R.plurals.age_minutes, count)
            AgeUnit.HOURS -> plural(R.plurals.age_hours, count)
            AgeUnit.DAYS -> plural(R.plurals.age_days, count)
        }
    }

    private fun plural(
        id: Int,
        count: Int,
    ) = context.resources.getQuantityString(id, count, count)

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
        val AMBER = Color.rgb(0xFF, 0xCC, 0x00)
        val GREY = Color.rgb(0x8E, 0x8E, 0x93)
    }
}
