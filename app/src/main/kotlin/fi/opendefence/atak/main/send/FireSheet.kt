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
import fi.opendefence.atak.main.core.handoff.FiresChoice
import fi.opendefence.atak.main.core.handoff.FiresForm
import fi.opendefence.atak.main.core.item.titleOf
import fi.opendefence.atak.main.core.send.FireRequest
import fi.opendefence.atak.main.inbox.listParams
import fi.opendefence.atak.main.marker.AGING
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MarkerEngine

/**
 * The Request sheet (`contract/IN-ATAK.md`, Fires, Asking), opened by the target button on ATAK's radial menu on a mark or
 * a drawn area that a fires plugin takes, or by a plugin's `P.FIRES_OPEN`: titled "Request: " and the item's name; the
 * switch, one segment for each plugin that takes it by its label, in the order they first offered, the one used last (or
 * the one that asked to open it) chosen at first, or with one plugin only its label as plain text; under it what the
 * chosen plugin says, each of its choices as a row of segments with its label and its default chosen (none, when the
 * plugin chose none), or, with more than [SEGMENTS] options, as one row naming the option chosen ("Choose" when none)
 * that opens the list of them all, or, with one option, as plain text, its label and the option's, already chosen; then
 * its line; then Cancel and the strong Send, off until every choice has a pick (the line under it names the first
 * without one), or the plugin's reason in Send's place when it turns Send off. ODMain adds no choice of its own.
 * Opening the sheet and each change of the switch ask the chosen plugin ([FireRequests.form]); an answer to an older
 * call is ignored, and none in 500 ms reads "No answer" with Send off. Without a writable feed FIRES the sheet says so
 * and Send is off, and with two of that name on two servers it says that, in Send to…'s words. Send makes the request for
 * the chosen plugin with the values chosen ([FireRequests.ask]).
 */
internal class FireSheet(
    private val context: Context,
    private val engine: MarkerEngine,
    private val settings: Settings,
    private val requests: FireRequests,
    /** Whether draw mode, the pen, the firing-area editor or an ODMain sheet has the screen. */
    private val busy: () -> Boolean,
) {
    private val look = engine.look

    /** What the sheet shows under the switch. */
    private enum class Shown { WAITING, ANSWERED, NO_ANSWER }

    /** Whether the target button shows on [item]: a live fires plugin takes it. */
    fun takes(item: MapItem): Boolean = requests.takers(item).isNotEmpty()

    /**
     * Opens the sheet on the item [uid], if ODMain is not busy, the item is still on the map and a live plugin takes it;
     * else it does nothing. [provider] is the plugin that asked, chosen first when it takes the item, else the one used
     * last. The plugins are read when the sheet opens and again at Send.
     */
    fun open(
        uid: String,
        provider: String? = null,
    ) {
        if (busy()) return
        val item = engine.find(uid) ?: return
        val takers = requests.takers(item)
        if (takers.isEmpty()) return
        val none = requests.feed() == null
        // With none, whether that is two servers with a feed of the name, as Send to… says it.
        val two = none && requests.twoFeeds()
        val segments = takers.map { requests.label(it) to Look.LIGHT }
        val first = provider?.takeIf { wanted -> takers.any { it.provider == wanted } } ?: settings.lastFires()
        var chosen = takers.indexOfFirst { it.provider == first }.coerceAtLeast(0)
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
            if (!sentOnce && shown == Shown.ANSWERED && answer != null && answer.send && picks.all { it >= 0 }) {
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
            // The switch spans the sheet as the choices under it do, two plugins or four; one is only a heading.
            if (segments.size == 1) {
                switch.addView(look.heading(segments.single().first), look.rowParams())
            } else {
                switch.addView(
                    look.segmented(segments, chosen) {
                        chosen = it
                        load()
                    },
                    look.rowParams(),
                )
            }
            choices.removeAllViews()
            val answer = form
            if (shown == Shown.NO_ANSWER) {
                choices.addView(look.caption(context.getString(R.string.fires_no_answer)), look.rowParams())
            }
            if (shown == Shown.ANSWERED && answer != null) {
                answer.choices.forEachIndexed { i, choice ->
                    if (choice.options.size == 1) {
                        // Nothing to pick: it is chosen, and shown as the words it is.
                        val only = "${choice.label}$JOIN${choice.options.single().label}"
                        choices.addView(look.heading(only), look.rowParams())
                    } else if (choice.options.size > SEGMENTS) {
                        // The list writes a pick only if the sheet is still open and this form still the one asked.
                        val call = asked
                        val pick = { option: Int ->
                            if (!closed && call == asked) {
                                picks = picks.toMutableList().also { list -> list[i] = option }
                                draw()
                            }
                        }
                        val now = picks[i].let { n -> if (n >= 0) choice.options[n].label else context.getString(R.string.fires_choose) }
                        choices.addView(
                            look.cell(caption = choice.label, value = "$now ›", onClick = { list(choice, picks[i], pick) }, slim = true),
                            look.rowParams(),
                        )
                    } else {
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
                }
                answer.line?.let { choices.addView(look.caption(it), look.rowParams()) }
            }
            val on = shown == Shown.ANSWERED && answer?.send == true && !none && picks.all { it >= 0 }
            val send =
                if (shown == Shown.ANSWERED && answer != null && !answer.send) {
                    look.chip(answer.why.orEmpty(), {}, enabled = false)
                } else {
                    look.chip(context.getString(R.string.fires_send), tap, Look.Kind.STRONG, enabled = on)
                }
            sendView = send
            foot.removeAllViews()
            foot.addView(look.grid(listOf(look.cancel { sheet.dismiss() }, send), 2), look.rowParams())
            // Send is dim for want of a pick: the first choice without one, by its label.
            val pick =
                answer?.takeIf { shown == Shown.ANSWERED && it.send }?.let { a ->
                    a.choices.indices
                        .firstOrNull { picks[it] < 0 }
                        ?.let { context.getString(R.string.fires_pick, a.choices[it].label) }
                }
            explain.text =
                when {
                    none -> noFeed(two)

                    // Why a Send did nothing, in the words the sheet already has.
                    failed == Asked.Why.ITEM -> context.getString(R.string.mark_gone)

                    failed == Asked.Why.PLUGIN -> context.getString(R.string.fires_no_answer)

                    failed == Asked.Why.FEED -> noFeed(requests.twoFeeds())

                    // What Send waits for when nothing else says.
                    pick != null -> pick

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
                    // A choice of one option counts as chosen; one the plugin chose none of is picked by the user.
                    picks = answer?.choices?.map { if (it.options.size == 1) 0 else it.first }.orEmpty()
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
        sheet = look.sheet(body, WIDTH_DP, context.getString(R.string.fires_title, titleOf(item.title)), onClose = { closed = true })
        load()
    }

    // What the sheet says of the feed: two servers have one named FIRES, as Send to… says it, or nobody has.
    private fun noFeed(two: Boolean): String =
        if (two) context.getString(R.string.send_two_feeds, FireRequest.FEED) else context.getString(R.string.fires_no_feed)

    /**
     * A sheet over the Request sheet with every option of [choice] as a chip, the one at [chosen] outlined in the accent
     * colour; a tap closes it and calls [pick].
     */
    private fun list(
        choice: FiresChoice,
        chosen: Int,
        pick: (Int) -> Unit,
    ) {
        lateinit var sheet: Dialog
        val chips =
            choice.options.mapIndexed { n, option ->
                look.chip(
                    option.label,
                    {
                        sheet.dismiss()
                        pick(n)
                    },
                    selected = n == chosen,
                )
            }
        // A long list scrolls inside the sheet; a last option alone spans its row.
        sheet = look.sheet(ScrollView(context).apply { addView(look.grid(chips, 2, spanLast = true)) }, LIST_WIDTH_DP, choice.label)
    }

    private companion object {
        const val WIDTH_DP = 400
        const val LIST_WIDTH_DP = 360

        /** A choice of one option reads its label, this, then the option's. */
        const val JOIN = ": "

        /** A choice of more than this many options is one row that opens a list. */
        const val SEGMENTS = 4
    }
}
