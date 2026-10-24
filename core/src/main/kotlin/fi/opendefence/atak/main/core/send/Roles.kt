package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.item.isUid

/**
 * ATAK's own roles, as ATAK 5.6 names them, that Send to… offers and the admin may name, in Send to…'s order, HQ first.
 * A role a contact claims comes from the network, so only these are recorded. Not Team Member: it is
 * ATAK's default role, so a send to it reaches nearly every phone.
 */
object Roles {
    val ATAK = listOf("HQ", "Team Lead", "Forward Observer", "RTO", "Sniper", "Medic", "K9")

    /** The most phones one role send reaches, and so the most a forced delete is sent to. */
    const val MAX_RECIPIENTS = 64

    /** Whether [text] is one of [ATAK]. */
    fun isRole(text: String): Boolean = text in ATAK

    /**
     * The phones a mark goes to of [online], those holding the role and reachable now, given those it went to [before]:
     * each of [before] still online, then the others, in their order, up to [MAX_RECIPIENTS] with [before], so a later
     * Undo reaches every one.
     */
    fun recipients(
        online: List<String>,
        before: Collection<String> = emptyList(),
    ): List<String> = online.filter { it in before } + online.filter { it !in before }.take(maxOf(0, MAX_RECIPIENTS - before.size))

    /** Whether the contact [uid] can get a role send: a well-formed uid, not this phone's ([me]), and seen lately ([current]). */
    fun isReachable(
        uid: String,
        me: String?,
        current: Boolean,
    ): Boolean = uid != me && isUid(uid) && current
}
