package fi.opendefence.atak.main.core.item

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

/** Where a request stands. SENT → RECEIVED → ACCEPTED or REJECTED; ACCEPTED → DONE. RECEIVED may be skipped. */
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
}

/** How urgent a request is: `p`. */
enum class Priority(
    internal val wire: String,
) {
    HIGH("high"),
    NORMAL("normal"),
    LOW("low"),
}

/** The effect a request wants: `e`, any, a drone or indirect fires. */
enum class Effect(
    internal val wire: String,
) {
    ANY("any"),
    UAS("uas"),
    IND("ind"),
}

/** Asks for something to be done about a mark, under one of ODMain's own topics. */
data class Request(
    val id: String,
    val topic: Topic,
    /** The uid of the mark the request is about. */
    val target: String,
    val priority: Priority = Priority.NORMAL,
    val effect: Effect = Effect.ANY,
    /** When it was asked, epoch seconds (`ts`); null when the copy had none, or one outside the window. */
    val asked: Long? = null,
) {
    init {
        require(asked == null || asked >= 0) { "a time since 1970" }
    }
}

/** A role's answer to a request. */
data class Answer(
    val requestId: String,
    val state: RequestState,
)

/**
 * The requests this device sent, and where each stands. An answer counts only if it matches a request we sent and is
 * a legal next state; anything else is dropped. Answers are not signed, so an answer proves nothing about who sent it.
 */
class SentRequests {
    private val states = mutableMapOf<String, RequestState>()

    fun sent(request: Request) {
        states[request.id] = RequestState.SENT
    }

    fun stateOf(requestId: String): RequestState? = states[requestId]

    /** Applies the answer and returns true, or returns false and changes nothing. */
    fun apply(answer: Answer): Boolean {
        val current = states[answer.requestId] ?: return false
        if (!current.canMoveTo(answer.state)) return false
        states[answer.requestId] = answer.state
        return true
    }
}

private val UID = Regex("[A-Za-z0-9._:-]{1,64}")
private val COT_TYPE = Regex("[A-Za-z0-9._-]{1,64}")

/** A CoT uid ODMain accepts: `[A-Za-z0-9._:-]{1,64}`, which fits ODMain's own 43-character `odmain-<UUID>` uids. */
fun isUid(text: String): Boolean = UID.matches(text)

/** A CoT type ODMain keeps from the network: `[A-Za-z0-9._-]{1,64}`. */
fun isCotType(text: String): Boolean = COT_TYPE.matches(text)
