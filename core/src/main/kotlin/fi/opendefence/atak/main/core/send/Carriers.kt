package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.Incoming

/**
 * When ODMain hides a fire request's or an answer's point on its own map (`contract/README.md`, Request fires and The
 * answer): once its stale has passed, counted from the copy's CoT time, so a stale set far ahead never keeps it longer.
 * The item stays, archived, for an answer that comes late.
 */
object Carriers {
    private const val MS_PER_S = 1_000L

    private val UID_PREFIXES =
        listOf(FireRequest.UID_PREFIX, FireAnswer.UID_PREFIX) + Incoming.UAVOPS_CARDS.map { "uavops.$it." }

    /** The largest asked time, epoch seconds: 12 digits, as the detail's grammar. */
    private const val MAX_ASKED_S = 999_999_999_999L

    /**
     * Whether the item whose request kind is [requestKind] (`odmain.req.k`) or whose answer kind is [answerKind]
     * (`odmain.ans.k`), with the CoT time [sent] (`odmain.local.sent`, epoch milliseconds as text) and the request's
     * asked time [asked] (`odmain.req.ts`, epoch seconds as text), has lapsed at [now]: a request [FireRequest.LAPSE_S]
     * after it, an answer [FireAnswer.STALE_S] after it. False for any other item, and for one with no readable time.
     * A request counts from its own asked time, which survives an ATAK restart, else from [sent]; an answer counts from
     * the copy's CoT time and never reads [asked].
     *
     * An answer fetched late from a feed and then restored counts from when this phone stored it.
     */
    fun lapsed(
        requestKind: String?,
        answerKind: String?,
        sent: String?,
        asked: String?,
        now: Long,
    ): Boolean {
        val life =
            when {
                requestKind != null -> FireRequest.LAPSE_S
                answerKind != null -> FireAnswer.STALE_S
                else -> return false
            }
        val askedS = if (requestKind != null) asked?.toLongOrNull()?.takeIf { it in 0..MAX_ASKED_S } else null
        val at = askedS?.let { it * MS_PER_S } ?: sent?.toLongOrNull() ?: return false
        return at <= now && now - at >= life * MS_PER_S
    }

    /**
     * Whether [uid] is that of an item no device shows as a mark, by its uid alone (`contract/README.md`, Carriers by
     * uid): ODMain's request and answer carriers and the cards UAVOps hides. For a copy whose detail this phone cannot
     * read, and for my feeds' history, which names items by uid only. The uid is the sender's word, as the detail is.
     */
    fun isCarrierUid(uid: String): Boolean = UID_PREFIXES.any { uid.startsWith(it) }
}
