package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.handoff.FiresForm

/** Why a request was not made. */
enum class AskRefusal {
    /** The item is gone, or not one a request may be about. */
    ITEM,

    /** No live fires plugin of that name takes the item, or the values or labels break the request's grammar. */
    PLUGIN,

    /** The feed is not writable now (nothing made), or the request did not reach the map (nothing sent). */
    FEED,
}

/** The feeds named [FireRequest.FEED] that Data Sync lets this user write, as the Request sheet opened. */
enum class FireFeeds {
    ONE,
    NONE,

    /** Two, on two servers: a request has no single feed to go to. */
    TWO,
}

/** What the Request sheet shows under its switch. */
enum class RequestShown {
    /** The chosen plugin was asked and has not answered. */
    WAITING,

    /** The plugin answered with a form. */
    ANSWERED,

    /** The plugin said nothing in time, or is gone. */
    NO_ANSWER,
}

/** The line under the Request sheet's buttons: what Send waits for, or why a Send did nothing. */
sealed interface RequestLine {
    /** Nothing to say. */
    data object Quiet : RequestLine

    /** Nobody can write the feed [FireRequest.FEED], or [two] servers have one of that name. */
    data class NoFeed(
        val two: Boolean,
    ) : RequestLine

    /** The item is gone. */
    data object MarkGone : RequestLine

    /** The plugin has not answered. */
    data object NoAnswer : RequestLine

    /** Send is dim for want of a pick on the choice called [choice]. */
    data class Pick(
        val choice: String,
    ) : RequestLine

    /** No TAK server is connected: a request made now waits for one. */
    data object Offline : RequestLine
}

/**
 * The Request sheet (`contract/IN-ATAK.md`, Fires, Asking) without its screen: which of the [providers] that take the item is
 * chosen, what that plugin answered and which option of each of its choices is picked, whether a Send was refused, was
 * made, or the sheet closed. `:app` draws it and does the calls: [load] before it asks the chosen plugin, [answered] with
 * what comes back, [toAsk] at a tap on Send. Every answer and every pick carries the [call] it was made for, so one that
 * comes late (after the switch moved, or the sheet closed) changes nothing. On the main thread only.
 */
class RequestSheetState(
    /** How many plugins take the item: the switch's segments, at least one. */
    val providers: Int,
    /** The plugin chosen at first, an index of 0 until [providers]. */
    first: Int,
    /** What Data Sync lets this user write, as the sheet opened. */
    val feeds: FireFeeds,
    /** Whether a request made now waits for a TAK server: read each time the line is drawn. */
    private val offline: () -> Boolean = { false },
) {
    init {
        require(providers >= 1 && first in 0 until providers) { "a plugin to start with" }
    }

    /** The plugin the switch is on. */
    var chosen: Int = first
        private set

    /** What the sheet shows under the switch. */
    var shown: RequestShown = RequestShown.WAITING
        private set

    /** What the chosen plugin answered, while [shown] is [RequestShown.ANSWERED]. */
    var form: FiresForm? = null
        private set

    /** The option picked on each choice of [form], or -1 for none yet. */
    var picks: List<Int> = emptyList()
        private set

    /** Why the last Send did nothing, until the plugin is asked again. */
    var refusal: AskRefusal? = null
        private set

    /** A request was made: Send does nothing more. */
    var sentOnce: Boolean = false
        private set

    /** The sheet is closed: nothing late changes it. */
    var closed: Boolean = false
        private set

    /** The number of the latest ask of a plugin; an answer or a pick for another is late. */
    var call: Int = 0
        private set

    /** What a tap on Send asks for: the plugin at [provider] (an index among the [providers]) with these values and labels. */
    class Ask(
        val provider: Int,
        val values: List<String>,
        val labels: List<String>,
    )

    /** The switch moves to [index]: the plugin there is to be asked, see [load]. */
    fun choose(index: Int): Int {
        require(index in 0 until providers) { "a plugin of the switch" }
        chosen = index
        return load()
    }

    /** The chosen plugin is asked again: whatever it answered before and any refusal is gone. Returns the call to answer. */
    fun load(): Int {
        call++
        shown = RequestShown.WAITING
        form = null
        picks = emptyList()
        refusal = null
        return call
    }

    /**
     * The plugin's answer to [call]: its form, or null for none. A choice of one option counts as picked; one the plugin
     * chose none of is left for the user. False, and nothing changes, when it is late.
     */
    fun answered(
        call: Int,
        answer: FiresForm?,
    ): Boolean {
        if (call != this.call || closed) return false
        form = answer
        picks = answer?.choices?.map { if (it.options.size == 1) 0 else it.first }.orEmpty()
        shown = if (answer == null) RequestShown.NO_ANSWER else RequestShown.ANSWERED
        return true
    }

    /** The user picked [option] on the choice [choice], on the form of [call]. False, and nothing changes, when it is late or no such option. */
    fun pick(
        call: Int,
        choice: Int,
        option: Int,
    ): Boolean {
        val choices = form?.choices ?: return false
        if (closed || call != this.call || choice !in choices.indices || option !in choices[choice].options.indices) return false
        picks = picks.toMutableList().also { it[choice] = option }
        return true
    }

    /** A Send made its request. */
    fun sent() {
        sentOnce = true
    }

    /** A Send did nothing, for [why]. */
    fun refused(why: AskRefusal) {
        refusal = why
    }

    /** The sheet closed. */
    fun close() {
        closed = true
    }

    /** Whether Send is on: the plugin answered, lets Send be, has a feed to send to, and every choice has a pick. */
    val sendEnabled: Boolean
        get() = shown == RequestShown.ANSWERED && form?.send == true && feeds == FireFeeds.ONE && picks.all { it >= 0 }

    /** The plugin's reason, shown in Send's place, when its answer turns Send off; else null. */
    val reason: String?
        get() {
            val answer = form ?: return null
            return if (shown == RequestShown.ANSWERED && !answer.send) answer.why.orEmpty() else null
        }

    /** What a tap on Send asks for, or null when it does nothing now: Send is off, or a request was already made. */
    fun toAsk(): Ask? {
        val answer = form ?: return null
        if (sentOnce || !sendEnabled) return null
        return Ask(chosen, answer.values(picks), answer.labels(picks))
    }

    /**
     * The line under the buttons. A missing feed comes first; then why a Send did nothing, in the sheet's own words
     * (for a feed that is not writable now, [twoFeedsNow] says whether two servers have one of that name, read only then);
     * then what Send waits for; then, when nothing else is to be said, that a request made now waits for a TAK server
     * ([offline] is read only then).
     */
    fun line(twoFeedsNow: () -> Boolean): RequestLine =
        when {
            feeds != FireFeeds.ONE -> RequestLine.NoFeed(feeds == FireFeeds.TWO)
            refusal == AskRefusal.ITEM -> RequestLine.MarkGone
            refusal == AskRefusal.PLUGIN -> RequestLine.NoAnswer
            refusal == AskRefusal.FEED -> RequestLine.NoFeed(twoFeedsNow())
            else -> unpicked()?.let { RequestLine.Pick(it) } ?: if (offline()) RequestLine.Offline else RequestLine.Quiet
        }

    // The first choice without a pick, by its label, while the plugin lets Send be.
    private fun unpicked(): String? {
        val answer = form?.takeIf { shown == RequestShown.ANSWERED && it.send } ?: return null
        return answer.choices.indices
            .firstOrNull { picks[it] < 0 }
            ?.let { answer.choices[it].label }
    }
}
