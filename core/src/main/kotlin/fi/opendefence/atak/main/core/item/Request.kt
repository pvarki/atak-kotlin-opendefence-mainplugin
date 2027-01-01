package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.config.ConfigText

/** What a request asks for: a token, `[a-z][a-z0-9-]{0,15}`, e.g. `example`. */
@JvmInline
value class Topic(
    val token: String,
) {
    init {
        require(isToken(token)) { "not a topic token" }
    }

    companion object {
        private val TOKEN = Regex("[a-z][a-z0-9-]{0,15}")

        fun isToken(text: String): Boolean = TOKEN.matches(text)

        /** The topic, or null if [text] is not a token. It never throws. */
        fun parse(text: String?): Topic? = text?.takeIf(::isToken)?.let(::Topic)
    }
}

/**
 * Where a request stands. SENT → RECEIVED → ACCEPTED or REJECTED; ACCEPTED → DONE. RECEIVED may be skipped. A later
 * answer may also open an accepted request again ([canStepTo]).
 */
enum class RequestState(
    internal val wire: String,
) {
    SENT("snt"),
    RECEIVED("rcv"),
    ACCEPTED("acc"),
    REJECTED("rej"),
    DONE("don"),
    ;

    fun canMoveTo(next: RequestState): Boolean =
        when (this) {
            SENT -> next == RECEIVED || next == ACCEPTED || next == REJECTED
            RECEIVED -> next == ACCEPTED || next == REJECTED
            ACCEPTED -> next == DONE
            REJECTED, DONE -> false
        }

    /**
     * Whether an answer in [next] may follow one in this state (`contract/README.md`): [canMoveTo]; one more answer in the
     * same state `rcv` or `acc`, which updates the line, as when a request is given to another team; or `rcv` after `acc`,
     * which opens it again, as after an abort or a cancel.
     */
    fun canStepTo(next: RequestState): Boolean =
        canMoveTo(next) || (next == this && (this == RECEIVED || this == ACCEPTED)) || (this == ACCEPTED && next == RECEIVED)
}

/**
 * Asks a fires plugin for something to be done about a mark or a drawn area, under one of ODMain's own topics. ODMain
 * reads no meaning into what was chosen: [x] is the plugin's own (`contract/README.md`, Request fires).
 */
data class Request(
    val id: String,
    val topic: Topic,
    /** The uid of the mark or the drawn area the request is about. */
    val target: String,
    /** The fires plugin asked: its provider (`to`). */
    val to: String,
    /** The values chosen in that plugin's sheet, in the order of its choices (`x`): at most [MAX_VALUES], each a [isValue]. */
    val x: List<String> = emptyList(),
    /** When it was asked, epoch seconds (`ts`); null when the copy had none, or one outside the window. */
    val asked: Long? = null,
    /** The asker's unit, its ORBAT id (`u`); null when the asker's My unit was not set. */
    val unit: String? = null,
    /** The request is about a drawn area, not a mark (`g`, the word `area`). */
    val area: Boolean = false,
) {
    init {
        require(isProvider(to)) { "not a provider" }
        require(isValues(x)) { "not the values of a plugin's choices" }
        require(asked == null || asked >= 0) { "a time since 1970" }
        require(unit == null || ConfigText.isId(unit)) { "unit is an ORBAT id" }
    }

    companion object {
        /** The most values a request carries: a plugin shows at most three choices. */
        const val MAX_VALUES = 3

        private val VALUE = Regex("[a-z0-9-]{1,16}")

        /** A plugin's word for an option, `[a-z0-9-]{1,16}`. */
        fun isValue(text: String): Boolean = VALUE.matches(text)

        /** Whether [values] are at most [MAX_VALUES] words of a plugin's. */
        fun isValues(values: List<String>): Boolean = values.size <= MAX_VALUES && values.all(::isValue)
    }
}

/**
 * A fires plugin's answer to a request, as ODMain carries it (`contract/README.md`, The answer): the new [state], the
 * plugin's own [line] for where the request stands, and [by], the plugin's label.
 */
data class Answer(
    val requestId: String,
    val state: RequestState,
    /** A text of 1 to [MAX_LINE] characters. */
    val line: String,
    /** A text of 1 to [MAX_BY] characters. */
    val by: String,
) {
    init {
        require(ConfigText.isId(requestId)) { "not a request id" }
        require(NetText.isText(line, MAX_LINE) && NetText.isText(by, MAX_BY)) { "not a line and a label" }
    }

    companion object {
        const val MAX_LINE = 48
        const val MAX_BY = 24
    }
}

private val UID = Regex("[A-Za-z0-9._:-]{1,64}")
private val COT_TYPE = Regex("[A-Za-z0-9._-]{1,64}")

/** A CoT uid ODMain accepts: `[A-Za-z0-9._:-]{1,64}`, which fits ODMain's own 43-character `odmain-<UUID>` uids. */
fun isUid(text: String): Boolean = UID.matches(text)

/** A CoT type ODMain keeps from the network: `[A-Za-z0-9._-]{1,64}`. */
fun isCotType(text: String): Boolean = COT_TYPE.matches(text)
