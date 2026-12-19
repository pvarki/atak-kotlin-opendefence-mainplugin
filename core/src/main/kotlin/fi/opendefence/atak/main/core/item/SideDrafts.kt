package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.symbol.Identity

/** One side's mark in the marker popup: what it is ([draft]), the [unit] picked for it and its [owner]. */
data class SideDraft(
    val draft: MarkDraft,
    val unit: String?,
    val owner: String?,
)

/**
 * The marker popup's mark across its side slider: the [shown] side's, friendly or a contact, and the other one's,
 * [away], as it was left. Among the contacts the mark is re-identified ([MarkDraft.reidentified]). To or from
 * Friendly, the shown one waits, and the other comes back as it was left, or the first time as [picked]'s opening
 * gives it, in the state shown: no type, ORBAT unit, picked unit or owner crosses over, so a contact never moves an
 * own unit's mark.
 */
data class SideDrafts(
    val shown: SideDraft,
    val away: SideDraft? = null,
) {
    /** With [identity] picked on the slider; [opening] is a side's mark before anything was picked for it. */
    fun picked(
        identity: Identity,
        opening: (Identity) -> SideDraft,
    ): SideDrafts {
        if ((identity == Identity.FRIEND) == shown.draft.own) return copy(shown = shown.copy(draft = shown.draft.reidentified(identity)))
        val back = away ?: opening(identity)
        val status = shown.draft.symbol.status
        val draft = back.draft.reidentified(identity).let { it.copy(symbol = it.symbol.copy(status = status)) }
        return SideDrafts(back.copy(draft = draft), shown)
    }
}
