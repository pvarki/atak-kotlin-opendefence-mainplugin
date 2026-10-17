package fi.opendefence.atak.main.handoff

import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.atakmap.coremap.conversions.CoordinateFormat
import com.atakmap.coremap.conversions.CoordinateFormatUtilities
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.handoff.Offer
import fi.opendefence.atak.main.core.handoff.Snapshot
import fi.opendefence.atak.main.core.item.splitStamp
import fi.opendefence.atak.main.core.relevance.AgeUnit
import fi.opendefence.atak.main.core.relevance.Freshness
import fi.opendefence.atak.main.core.relevance.age
import fi.opendefence.atak.main.core.relevance.ages
import fi.opendefence.atak.main.core.relevance.freshness
import fi.opendefence.atak.main.core.relevance.lifetimeMs
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import fi.opendefence.atak.main.marker.AGING
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerLabels
import fi.opendefence.atak.main.marker.told

/**
 * The chooser when two or more offers take a mark: the mark on top, as the user saw it at the tap, then one row per
 * offer, the one used last first with a dot. A row closes the chooser before the hand-off goes out, so a provider's
 * sheet never sits on an ODMain one. Nothing is sent from here: a mis-pick costs one Cancel in the provider's sheet.
 */
internal class HandoffChooser(
    private val context: Context,
    private val engine: MarkerEngine,
) {
    private val look = engine.look

    /** Shows [offers] for [mark]; [lastUsed] marks the first row when it is that one; [pick] hands the mark on. */
    fun show(
        mark: Snapshot,
        identity: Identity,
        offers: List<Offer>,
        lastUsed: String?,
        staleHours: Int,
        label: (Offer) -> String,
        pick: (Offer) -> Unit,
    ) {
        var sheet: Dialog? = null
        // It closes when the phone turns, a call comes in or ATAK pauses: nothing could have been sent from it.
        val body =
            object : LinearLayout(context) {
                override fun onConfigurationChanged(changed: Configuration?) {
                    super.onConfigurationChanged(changed)
                    sheet?.dismiss()
                }

                override fun onWindowFocusChanged(focused: Boolean) {
                    super.onWindowFocusChanged(focused)
                    if (!focused) sheet?.dismiss()
                }
            }
        body.orientation = LinearLayout.VERTICAL
        body.addView(header(mark, identity, staleHours))
        offers.forEachIndexed { index, offer ->
            val dot = if (index == 0 && offer.key == lastUsed) DOT else null
            val row =
                look.row(offer.symbol.sidc, label(offer), false, {
                    sheet?.dismiss()
                    pick(offer)
                }, null, dot)
            body.addView(row, look.rowParams())
        }
        body.addView(look.chip(context.getString(R.string.cancel), { sheet?.dismiss() }, Look.Kind.QUIET), look.rowParams())
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    // The mark as the provider will show it first: its symbol and name; its stamp and who placed it; its age and MGRS.
    // Not tappable, so nothing moves behind the sheet.
    private fun header(
        mark: Snapshot,
        identity: Identity,
        staleHours: Int,
    ): LinearLayout {
        val (stamp, name) = mark.name?.let(::splitStamp) ?: (null to MarkerLabels(context).identity(identity))
        val by =
            when {
                mark.own -> context.getString(R.string.by_you)
                mark.owner != null -> context.getString(R.string.by, mark.owner)
                else -> null
            }
        val now = System.currentTimeMillis()
        val age = age(mark.time, now)
        val told = told(context, age)
        val state = if (ages(mark.type)) freshness(mark.time, now, lifetimeMs(staleHours)) else Freshness.FRESH
        val seen =
            when {
                state == Freshness.STALE -> context.getString(R.string.may_have_moved, told)
                age.unit == AgeUnit.MINUTES && age.count < 1 -> context.getString(R.string.seen_now)
                else -> context.getString(R.string.seen_ago, told)
            }
        val mgrs = CoordinateFormatUtilities.formatToString(GeoPoint(mark.lat, mark.lon), CoordinateFormat.MGRS)
        val text =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(
                    TextView(context).apply {
                        text = name
                        textSize = 17f // sp
                        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        setTextColor(Color.WHITE)
                        setPadding(look.dp(12), 0, 0, 0)
                    },
                )
                addView(line(look.caption(stamp?.trimEnd('-').orEmpty(), mono = true), by?.let { look.caption(it) }))
                val ageing = look.caption(seen).apply { if (state != Freshness.FRESH) setTextColor(AGING) }
                addView(line(ageing, look.caption(mgrs, mono = true)))
            }
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            // A mark whose client sends no APP-6D code, or one ATAK cannot draw, shows its identity's plain frame.
            val size = look.dp(ICON_DP)
            val drawn =
                mark.sidc?.let { engine.icon(it, size) } ?: engine.icon(MilSymbol(identity, SymbolSet.LAND_UNIT, "000000").sidc, size)
            val icon = ImageView(context).apply { setImageDrawable(drawn) }
            addView(icon, LinearLayout.LayoutParams(look.dp(ICON_DP + 8), ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    // Caption parts on one line, a dot apart; an empty part is left out.
    private fun line(vararg parts: TextView?): LinearLayout =
        LinearLayout(context).apply {
            parts.filterNotNull().filter { it.text.isNotEmpty() }.forEachIndexed { index, part ->
                if (index > 0) {
                    addView(look.caption(SEPARATOR).apply { setPadding(look.dp(4), 0, look.dp(4), 0) })
                    part.setPadding(0, 0, 0, 0)
                }
                addView(part)
            }
        }

    private companion object {
        const val WIDTH_DP = 360
        const val ICON_DP = 40
        const val DOT = "●"
        const val SEPARATOR = "·"
    }
}
