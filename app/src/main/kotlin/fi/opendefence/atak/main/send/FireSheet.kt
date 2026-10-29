package fi.opendefence.atak.main.send

import android.app.Dialog
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.atakmap.android.maps.MapItem
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.item.Effect
import fi.opendefence.atak.main.core.item.Priority
import fi.opendefence.atak.main.core.item.titleOf
import fi.opendefence.atak.main.core.send.FireRequest
import fi.opendefence.atak.main.handoff.Handoffs
import fi.opendefence.atak.main.inbox.listParams
import fi.opendefence.atak.main.marker.AGING
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MarkerEngine

/**
 * The Request fires sheet (`contract/IN-ATAK.md`, Fires, Asking), opened by the target button on ATAK's radial menu and
 * by Send to…'s Request fires › row, on a hostile or unknown mark or a drawn area: the title `Request fires: ` and the
 * item's name; ODMain's own choices, the priority (Normal first) and the effect wanted (Any first); one row for each
 * family plugin that makes its own kind of request and takes the item, drawn as Send to… draws a plugin's row; then
 * Cancel and the strong Send, which makes ODMain's own request ([FireRequests.ask]). A plugin's row closes the sheet and
 * hands the item on, as a Send to… row does, and the plugin's own screen asks. Without a writable feed FIRES the sheet
 * says so and Send is off; the plugins' rows still work. Rows are read when the sheet opens and again at the tap.
 */
internal class FireSheet(
    private val context: Context,
    private val engine: MarkerEngine,
    private val handoffs: Handoffs,
    private val requests: FireRequests,
) {
    private val look = engine.look

    /** Whether a request may be about [item], the rule of the target button and of Send to…'s row. */
    fun takes(item: MapItem): Boolean = requests.canAsk(item)

    /** Whether Data Sync has no writable feed FIRES: the sheet's Send is off, and Send to…'s row says so. */
    fun feedless(): Boolean = requests.feed() == null

    /**
     * Opens the sheet on the item [uid], if it is still on the map and a request may be about it. It opens over what is
     * up already; [closeMenu] closes that, such as Send to…, once a request went out or a plugin's row was tapped.
     */
    fun open(
        uid: String,
        closeMenu: () -> Unit = {},
    ) {
        val item = engine.find(uid)?.takeIf(::takes) ?: return
        val plugins = handoffs.firesRows(item)
        val none = requests.feed() == null
        var priority = Priority.NORMAL
        var effect = Effect.ANY
        val explain = look.caption().apply { setTextColor(AGING) }
        if (none) explain.text = context.getString(R.string.fires_no_feed)
        val priorities = LinearLayout(context)
        val effects = LinearLayout(context)
        lateinit var sheet: Dialog
        lateinit var send: View

        // The control shows a choice only as it is built, so each is built again at a tap.
        fun pick() {
            priorities.removeAllViews()
            effects.removeAllViews()
            val levels = PRIORITIES.map { (_, words) -> context.getString(words) to Look.LIGHT }
            priorities.addView(
                look.segmented(levels, PRIORITIES.indexOfFirst { it.first == priority }) {
                    priority = PRIORITIES[it].first
                    pick()
                },
            )
            val wanted = EFFECTS.map { (_, words) -> context.getString(words) to Look.LIGHT }
            effects.addView(
                look.segmented(wanted, EFFECTS.indexOfFirst { it.first == effect }) {
                    effect = EFFECTS[it].first
                    pick()
                },
            )
        }
        pick()
        // One request per tap that worked: a refused Send stays live, so the user can try again.
        var sentOnce = false
        val tap = {
            if (!sentOnce) {
                val sent = requests.ask(uid, priority, effect) is Asked.Sent
                if (sent) {
                    sentOnce = true
                    send.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    sheet.dismiss()
                    closeMenu()
                } else {
                    explain.text = context.getString(R.string.send_not_sent, FireRequest.FEED)
                }
            }
        }
        send = look.chip(context.getString(R.string.fires_send), tap, Look.Kind.STRONG, enabled = !none)
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        list.addView(priorities, look.rowParams())
        list.addView(effects, look.rowParams())
        for (offer in plugins) {
            // The same call as a Send to… row: the plugin's own screen takes over, and asks when its user sends.
            val row =
                look.glyphRow(SHARE, handoffs.sendRow(offer), CHEVRON, {
                    sheet.dismiss()
                    closeMenu()
                    handoffs.start(uid, offer)
                })
            list.addView(row, look.rowParams())
        }
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(ScrollView(context).apply { addView(list) }, listParams())
                addView(look.grid(listOf(look.cancel { sheet.dismiss() }, send), 2), look.rowParams())
                addView(explain, look.rowParams())
            }
        sheet = look.sheet(body, WIDTH_DP, context.getString(R.string.fires_title, titleOf(item.title)))
    }

    private companion object {
        const val WIDTH_DP = 400
        const val SHARE = "↗"
        const val CHEVRON = "›"
        val PRIORITIES =
            listOf(
                Priority.HIGH to R.string.fires_high,
                Priority.NORMAL to R.string.fires_normal,
                Priority.LOW to R.string.fires_low,
            )
        val EFFECTS = listOf(Effect.ANY to R.string.fires_any, Effect.UAS to R.string.fires_drone, Effect.IND to R.string.fires_indirect)
    }
}
