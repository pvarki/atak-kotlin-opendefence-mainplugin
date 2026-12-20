package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.handoff.FiresApi
import fi.opendefence.atak.main.core.inbox.InboxPost
import fi.opendefence.atak.main.core.inbox.Post
import fi.opendefence.atak.main.core.item.Answer
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.item.RequestState

/** The latest answer [OwnRequests] applied to a request. */
data class Latest(
    val state: RequestState,
    /** The plugin's line, a text of 1 to [Answer.MAX_LINE] characters. */
    val line: String,
    /** The plugin's label. */
    val by: String,
    /** When the answer was made, epoch milliseconds: what orders two answers in one state. */
    val at: Long,
)

/** A request this device made: it, the plugin's label, the mark's name, when it was asked and its latest answer, if one was applied. */
data class Own(
    val request: Request,
    /** The label of the fires plugin asked, as the asker saw it: a text of 1 to [FiresApi.MAX_LABEL] characters. */
    val label: String,
    /** The mark's name as the map holds it, with its placing stamp if any. */
    val name: String,
    /** When it was asked, epoch milliseconds. */
    val asked: Long,
    val latest: Latest? = null,
) {
    /** Where it stands: [RequestState.SENT] until an answer came. */
    val state: RequestState get() = latest?.state ?: RequestState.SENT

    /** Whether no plugin took it within [FireRequest.LAPSE_S] of its asking, as of [now], epoch milliseconds: no `acc` ever came, nor a `rej`. */
    fun lapsed(now: Long): Boolean =
        (state == RequestState.SENT || state == RequestState.RECEIVED) && now >= asked + FireRequest.LAPSE_S * MS_PER_S
}

/** One row of the Inbox under Sent: [own] and whether it [lapsed]. */
data class OwnRow(
    val own: Own,
    val lapsed: Boolean,
) {
    /**
     * Its Inbox post, from ODMain itself: the plugin's label, `: ` and the mark's name; under it the latest answer's line
     * alone, as `Launched 1412` (an answer's line is as long as a post's may be), else [lapsedLine] once it lapsed, else
     * nothing, and the state word stands. Null when [lapsedLine] is no text the Inbox may show.
     */
    fun post(lapsedLine: String): Post? {
        val latest = own.latest
        val line =
            when {
                lapsed -> lapsedLine
                latest != null -> latest.line
                else -> null
            }
        return try {
            InboxPost.of(own.request, own.state, FireRequest.title(own.label, own.name), line)
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}

/**
 * The fire requests this device made, and how each is going (`contract/README.md`, The answer): the Inbox's Sent rows.
 * An answer counts only for a request made here, as a legal next state, or as a newer `rcv` or `acc`, which updates
 * the line; answers are not signed, so one proves nothing about who sent it. At most [MAX_ROWS] are held, the oldest
 * dropped first, and one is kept up to a day after its asking. Not thread-safe: use it on the map's thread.
 */
class OwnRequests {
    private val held = LinkedHashMap<String, Own>()

    /**
     * Holds [request], just made, to the plugin [label], for the mark [name], asked at [now], epoch milliseconds, unless
     * its asking time says other.
     */
    fun add(
        request: Request,
        label: String,
        name: String,
        now: Long,
    ) {
        held.values.removeAll { now >= it.asked + KEEP_MS }
        if (request.id in held) return
        held[request.id] = Own(request, label, name, request.asked?.times(MS_PER_S) ?: now)
        while (held.size > MAX_ROWS) held.remove(held.keys.first())
    }

    /** Takes the request [id] back: it never went out. */
    fun forget(id: String) {
        held.remove(id)
    }

    /** Whether this device made the request [id]. */
    fun has(id: String): Boolean = id in held

    /** The request [id], if this device made it. */
    operator fun get(id: String): Own? = held[id]

    /**
     * Applies [answer], made at [at], epoch milliseconds, and returns true; or returns false and changes nothing: not a
     * request made here, not a legal next state ([RequestState.canMoveTo]), and not an answer in the same state `rcv` or
     * `acc` newer than the latest ([RequestState.canStepTo]).
     */
    fun apply(
        answer: Answer,
        at: Long,
    ): Boolean {
        val own = held[answer.requestId] ?: return false
        val latest = own.latest
        val moves =
            own.state.canMoveTo(answer.state) ||
                (latest != null && own.state == answer.state && own.state.canStepTo(answer.state) && at > latest.at)
        if (!moves) return false
        held[answer.requestId] = own.copy(latest = Latest(answer.state, answer.line, answer.by, at))
        return true
    }

    /** The ids of the requests that lapsed as of [now], epoch milliseconds. */
    fun lapsed(now: Long): Set<String> = held.values.filter { it.lapsed(now) }.mapTo(LinkedHashSet()) { it.request.id }

    /** The Inbox's Sent rows as of [now], epoch milliseconds, newest first. A request is a row up to a day after its asking. */
    fun rows(now: Long): List<OwnRow> =
        held.values
            .filter { now < it.asked + KEEP_MS }
            .reversed()
            .sortedByDescending { it.asked }
            .map { OwnRow(it, it.lapsed(now)) }

    companion object {
        const val MAX_ROWS = 50

        // How long a request stays after its asking: the longest an Inbox post lives.
        private const val KEEP_MS = InboxPost.TTL_MAX_MS
    }
}

private const val MS_PER_S = 1_000L
