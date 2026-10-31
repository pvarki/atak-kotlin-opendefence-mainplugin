package fi.opendefence.atak.main.core.send

/**
 * When ODMain hides a fire request's or an answer's point on its own map (`contract/README.md`, Request fires and The
 * answer): once its stale has passed, counted from the copy's CoT time, so a stale set far ahead never keeps it longer.
 * The item stays, archived, for an answer that comes late.
 */
object Carriers {
    private const val MS_PER_S = 1_000L

    /**
     * Whether the item whose request kind is [requestKind] (`odmain.req.k`) or whose answer kind is [answerKind]
     * (`odmain.ans.k`), with the CoT time [sent] (`odmain.local.sent`, epoch milliseconds as text), has lapsed at
     * [now]: a request [FireRequest.LAPSE_S] after it, an answer [FireAnswer.STALE_S] after it. False for any other
     * item, and for one with no readable time.
     */
    fun lapsed(
        requestKind: String?,
        answerKind: String?,
        sent: String?,
        now: Long,
    ): Boolean {
        val life =
            when {
                requestKind != null -> FireRequest.LAPSE_S
                answerKind != null -> FireAnswer.STALE_S
                else -> return false
            }
        val at = sent?.toLongOrNull() ?: return false
        return at <= now && now - at >= life * MS_PER_S
    }
}
