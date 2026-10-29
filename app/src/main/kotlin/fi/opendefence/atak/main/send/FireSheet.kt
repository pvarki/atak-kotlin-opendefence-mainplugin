package fi.opendefence.atak.main.send

import android.app.Dialog
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.atakmap.android.maps.MapItem
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.handoff.FiresForm
import fi.opendefence.atak.main.core.item.titleOf
import fi.opendefence.atak.main.core.send.FireRequest
import fi.opendefence.atak.main.inbox.listParams
import fi.opendefence.atak.main.marker.AGING
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MarkerEngine

/**
 * The Request sheet (`contract/IN-ATAK.md`, Fires, Asking), opened by the target button on ATAK's radial menu on a mark or
 * a drawn area that a fires plugin takes: the item's name; the switch, one segment for each plugin that takes it by its
 * label, in the order they first offered, the one used last chosen at first; under it what the chosen plugin says, each of
 * its choices as a row of segments with its label and its default chosen, then its line; then Cancel and the strong Send,
 * or the plugin's reason in Send's place when it turns Send off. ODMain adds no choice of its own. Opening the sheet and
 * each change of the switch ask the chosen plugin ([FireRequests.form]); an answer to an older call is ignored, and none in
 * 500 ms reads "No answer" with Send off. Without a writable feed FIRES the sheet says so and Send is off. Send makes the
 * request for the chosen plugin with the values chosen ([FireRequests.ask]).
 */
internal class FireSheet(
    private val context: Context,
    private val engine: MarkerEngine,
    private val settings: Settings,
    private val requests: FireRequests,
) {
    private val look = engine.look

    /** What the sheet shows under the switch. */
    private enum class Shown { WAITING, ANSWERED, NO_ANSWER }

    /** Whether the target button shows on [item]: a live fires plugin takes it. */
    fun takes(item: MapItem): Boolean = requests.takers(item).isNotEmpty()

    /**
     * Opens the sheet on the item [uid], if it is still on the map and a live plugin takes it, over what is up already.
     * The plugins are read when the sheet opens and again at Send.
     */
    fun open(uid: String) {
        val item = engine.find(uid) ?: return
        val takers = requests.takers(item)
        if (takers.isEmpty()) return
        val none = requests.feed() == null
        val segments = takers.map { requests.label(it) to Look.LIGHT }
        var chosen = takers.indexOfFirst { it.provider == settings.lastFires() }.coerceAtLeast(0)
        var shown = Shown.WAITING
        var form: FiresForm? = null
        var picks = emptyList<Int>()
        var failed: Asked.Why? = null
        var sentOnce = false
        var closed = false
        var asked = 0
        var sendView: View? = null
        val explain = look.caption().apply { setTextColor(AGING) }
        val switch = LinearLayout(context)
        val choices = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val foot = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        lateinit var sheet: Dialog
        lateinit var load: () -> Unit

        // One request per tap that worked: a refused Send stays live, so the user can try again.
        lateinit var draw: () -> Unit
        val tap = {
            val answer = form
            if (!sentOnce && shown == Shown.ANSWERED && answer != null && answer.send) {
                val values = answer.values(picks)
                val asked = requests.ask(uid, takers[chosen].provider, values, answer.labels(picks))
                if (asked is Asked.Sent) {
                    sentOnce = true
                    sendView?.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    sheet.dismiss()
                } else {
                    failed = (asked as? Asked.Refused)?.why ?: Asked.Why.FEED
                    draw()
                }
            }
        }

        // The controls show a choice only as they are built, so each is built again at a tap.
        draw = {
            switch.removeAllViews()
            // The switch spans the sheet as the choices under it do, one plugin or four.
            switch.addView(
                look.segmented(segments, chosen) {
                    chosen = it
                    load()
                },
                look.rowParams(),
            )
            choices.removeAllViews()
            val answer = form
            if (shown == Shown.NO_ANSWER) {
                choices.addView(look.caption(context.getString(R.string.fires_no_answer)), look.rowParams())
            }
            if (shown == Shown.ANSWERED && answer != null) {
                answer.choices.forEachIndexed { i, choice ->
                    choices.addView(look.caption(choice.label), look.rowParams())
                    val options = choice.options.map { it.label to Look.LIGHT }
                    choices.addView(
                        look.segmented(options, picks[i]) {
                            picks = picks.toMutableList().also { list -> list[i] = it }
                            draw()
                        },
                        look.rowParams(),
                    )
                }
                answer.line?.let { choices.addView(look.caption(it), look.rowParams()) }
            }
            val on = shown == Shown.ANSWERED && answer?.send == true && !none
            val send =
                if (shown == Shown.ANSWERED && answer != null && !answer.send) {
                    look.chip(answer.why.orEmpty(), {}, enabled = false)
                } else {
                    look.chip(context.getString(R.string.fires_send), tap, Look.Kind.STRONG, enabled = on)
                }
            sendView = send
            foot.removeAllViews()
            foot.addView(look.grid(listOf(look.cancel { sheet.dismiss() }, send), 2), look.rowParams())
            explain.text =
                when {
                    none -> context.getString(R.string.fires_no_feed)

                    // Why a Send did nothing, in the words the sheet already has.
                    failed == Asked.Why.ITEM -> context.getString(R.string.mark_gone)

                    failed == Asked.Why.PLUGIN -> context.getString(R.string.fires_no_answer)

                    failed == Asked.Why.FEED -> context.getString(R.string.fires_no_feed)

                    else -> ""
                }
        }

        // Asks the plugin the switch is on; what an earlier call says, if it comes late, is ignored.
        load = {
            val call = ++asked
            shown = Shown.WAITING
            form = null
            failed = null
            draw()
            requests.form(uid, takers[chosen].provider) { answer ->
                if (call == asked && !closed) {
                    form = answer
                    picks = answer?.choices?.map { it.first }.orEmpty()
                    shown = if (answer == null) Shown.NO_ANSWER else Shown.ANSWERED
                    draw()
                }
            }
        }

        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        list.addView(switch, look.rowParams())
        list.addView(choices, look.rowParams())
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(ScrollView(context).apply { addView(list) }, listParams())
                addView(foot, look.rowParams())
                addView(explain, look.rowParams())
            }
        draw()
        sheet = look.sheet(body, WIDTH_DP, titleOf(item.title), onClose = { closed = true })
        load()
    }

    private companion object {
        const val WIDTH_DP = 400
    }
}
