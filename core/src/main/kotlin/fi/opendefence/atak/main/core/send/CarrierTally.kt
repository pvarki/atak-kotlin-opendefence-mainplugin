package fi.opendefence.atak.main.core.send

/**
 * What one pass over the map found of the fire carriers, as counts: [requests] and [answers] by their detail's kind,
 * [uidOnly] items with an ODMain carrier's uid and no kind, those with a [withSent] note or a [withAsked] time, those
 * [visible], [lapsed] and, of the visible, [hidden] by the pass.
 */
data class CarrierCounts(
    val requests: Int = 0,
    val answers: Int = 0,
    val uidOnly: Int = 0,
    val withSent: Int = 0,
    val withAsked: Int = 0,
    val visible: Int = 0,
    val lapsed: Int = 0,
    val hidden: Int = 0,
) {
    /** The counts as a log line: only numbers, never a uid, a name, a time or a position. */
    fun line(): String =
        "carriers: $requests requests, $answers answers, $uidOnly by uid only, $withSent with sent, $withAsked with asked, " +
            "$visible visible, $lapsed lapsed, $hidden hidden"
}

/**
 * Counts the fire carriers a pass over the map meets, and decides which to hide ([Carriers.lapsed]), so the log can say
 * what a point still on the map looks like to the pass. A pass is [note] for each item, then [end]. Map thread only.
 */
class CarrierTally {
    private var counts = CarrierCounts()
    private var last: CarrierCounts? = null

    /**
     * Notes one item of the pass: its [uid], the request kind and answer kind its detail gave, its CoT time [sent] and the
     * request's [asked] time as text, whether it is [visible], at [now], epoch milliseconds. Whether the pass hides it:
     * visible and lapsed. An item with neither kind is no carrier, and is only counted when its uid says it should be.
     */
    fun note(
        uid: String?,
        requestKind: String?,
        answerKind: String?,
        sent: String?,
        asked: String?,
        visible: Boolean,
        now: Long,
    ): Boolean {
        if (requestKind == null && answerKind == null) {
            if (uid != null && (uid.startsWith(FireRequest.UID_PREFIX) || uid.startsWith(FireAnswer.UID_PREFIX))) {
                counts = counts.copy(uidOnly = counts.uidOnly + 1)
            }
            return false
        }
        val lapsed = Carriers.lapsed(requestKind, answerKind, sent, asked, now)
        val hide = visible && lapsed
        val request = requestKind != null
        counts =
            counts.copy(
                requests = counts.requests + count(request),
                answers = counts.answers + count(!request),
                withSent = counts.withSent + count(sent != null),
                withAsked = counts.withAsked + count(request && asked != null),
                visible = counts.visible + count(visible),
                lapsed = counts.lapsed + count(lapsed),
                hidden = counts.hidden + count(hide),
            )
        return hide
    }

    /** The pass's counts when they differ from the pass before's, else null. The tally starts the next pass empty. */
    fun end(): CarrierCounts? {
        val pass = counts
        counts = CarrierCounts()
        if (pass == last) return null
        last = pass
        return pass
    }

    private fun count(yes: Boolean) = if (yes) 1 else 0
}
