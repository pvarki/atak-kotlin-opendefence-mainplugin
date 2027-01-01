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
import fi.opendefence.atak.main.core.handoff.FiresOffer
import fi.opendefence.atak.main.core.item.titleOf
import fi.opendefence.atak.main.core.send.FireFeeds
import fi.opendefence.atak.main.core.send.FireRequest
import fi.opendefence.atak.main.core.send.RequestLine
import fi.opendefence.atak.main.core.send.RequestSheetState
import fi.opendefence.atak.main.core.send.RequestShown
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
 * and Send is off, and with two of that name on two servers it says that, in Send to…'s words. With no TAK server
 * connected it says so, and that the request goes once one is. Send makes the request for the chosen plugin with the
 * values chosen ([FireRequests.ask]). `:core`'s [RequestSheetState] holds what the sheet knows and decides what Send
 * does and which line shows; this draws it and does the calls.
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
        val first = provider?.takeIf { wanted -> takers.any { it.provider == wanted } } ?: settings.lastFires()
        val state =
            RequestSheetState(takers.size, takers.indexOfFirst { it.provider == first }.coerceAtLeast(0), feeds(), requests::offline)
        RequestView(uid, takers, state).show(context.getString(R.string.fires_title, titleOf(item.title)))
    }

    // Whether Data Sync lets this user write one feed named FIRES, none, or two on two servers, as Send to… says it.
    private fun feeds(): FireFeeds =
        when {
            requests.feed() != null -> FireFeeds.ONE
            requests.twoFeeds() -> FireFeeds.TWO
            else -> FireFeeds.NONE
        }

    /**
     * One open sheet on the item [uid], for the plugins [takers]: [render] draws [state] in three parts, the switch, the
     * choices and the foot. The controls show a choice only as they are built, so each is built again at a tap.
     */
    private inner class RequestView(
        private val uid: String,
        private val takers: List<FiresOffer>,
        private val state: RequestSheetState,
    ) {
        private val segments = takers.map { requests.label(it) to Look.LIGHT }
        private val explain = look.caption().apply { setTextColor(AGING) }
        private val switch = LinearLayout(context)
        private val choices = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        private val foot = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        private var sendView: View? = null
        private lateinit var sheet: Dialog

        fun show(title: String) {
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
            render()
            sheet = look.sheet(body, WIDTH_DP, title, onClose = { state.close() })
            load(state.load())
        }

        // Asks the plugin the switch is on; what an earlier call says, if it comes late, is ignored.
        private fun load(call: Int) {
            render()
            requests.form(uid, takers[state.chosen].provider) { answer ->
                if (state.answered(call, answer)) render()
            }
        }

        private fun render() {
            renderSwitch()
            renderChoices()
            renderFoot()
        }

        // The switch spans the sheet as the choices under it do, two plugins or four; one is only a heading.
        private fun renderSwitch() {
            switch.removeAllViews()
            if (segments.size == 1) {
                switch.addView(look.heading(segments.single().first), look.rowParams())
            } else {
                switch.addView(look.segmented(segments, state.chosen) { load(state.choose(it)) }, look.rowParams())
            }
        }

        private fun renderChoices() {
            choices.removeAllViews()
            if (state.shown == RequestShown.NO_ANSWER) {
                choices.addView(look.caption(context.getString(R.string.fires_no_answer)), look.rowParams())
            }
            val answer = state.form
            if (state.shown != RequestShown.ANSWERED || answer == null) return
            answer.choices.forEachIndexed { i, choice ->
                when {
                    choice.options.size == 1 -> onlyOption(choice)
                    choice.options.size > SEGMENTS -> listRow(i, choice)
                    else -> segmentsRow(i, choice)
                }
            }
            answer.line?.let { choices.addView(look.caption(it), look.rowParams()) }
        }

        // Nothing to pick: it is chosen, and shown as the words it is.
        private fun onlyOption(choice: FiresChoice) {
            val only = "${choice.label}$JOIN${choice.options.single().label}"
            choices.addView(look.heading(only), look.rowParams())
        }

        // One row naming the option chosen that opens the list; the list writes a pick only if the sheet is still open and
        // this form still the one asked.
        private fun listRow(
            i: Int,
            choice: FiresChoice,
        ) {
            val call = state.call
            val pick = { option: Int -> if (state.pick(call, i, option)) render() }
            val now = state.picks[i].let { n -> if (n >= 0) choice.options[n].label else context.getString(R.string.fires_choose) }
            choices.addView(
                look.cell(caption = choice.label, value = "$now ›", onClick = { list(choice, state.picks[i], pick) }, slim = true),
                look.rowParams(),
            )
        }

        private fun segmentsRow(
            i: Int,
            choice: FiresChoice,
        ) {
            val call = state.call
            choices.addView(look.caption(choice.label), look.rowParams())
            val options = choice.options.map { it.label to Look.LIGHT }
            choices.addView(look.segmented(options, state.picks[i]) { if (state.pick(call, i, it)) render() }, look.rowParams())
        }

        // Send, or the plugin's reason in its place; Cancel; and the line under them.
        private fun renderFoot() {
            val reason = state.reason
            val send =
                if (reason != null) {
                    look.chip(reason, {}, enabled = false)
                } else {
                    look.chip(context.getString(R.string.fires_send), ::tap, Look.Kind.STRONG, enabled = state.sendEnabled)
                }
            sendView = send
            foot.removeAllViews()
            foot.addView(look.grid(listOf(look.cancel { sheet.dismiss() }, send), 2), look.rowParams())
            explain.text = words(state.line(requests::twoFeeds))
        }

        // One request per tap that worked: a refused Send stays live, so the user can try again.
        private fun tap() {
            val ask = state.toAsk() ?: return
            when (val result = requests.ask(uid, takers[ask.provider].provider, ask.values, ask.labels)) {
                is Asked.Sent -> {
                    state.sent()
                    sendView?.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    sheet.dismiss()
                }

                is Asked.Refused -> {
                    state.refused(result.why)
                    render()
                }
            }
        }

        // The line under the buttons: what Send waits for, or why a Send did nothing, in the words the sheet already has.
        private fun words(line: RequestLine): String =
            when (line) {
                RequestLine.Quiet -> ""
                is RequestLine.NoFeed -> noFeed(line.two)
                RequestLine.MarkGone -> context.getString(R.string.mark_gone)
                RequestLine.NoAnswer -> context.getString(R.string.fires_no_answer)
                is RequestLine.Pick -> context.getString(R.string.fires_pick, line.choice)
                RequestLine.Offline -> context.getString(R.string.fires_offline)
            }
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
