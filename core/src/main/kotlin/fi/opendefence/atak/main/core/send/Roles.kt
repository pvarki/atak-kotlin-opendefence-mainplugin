package fi.opendefence.atak.main.core.send

/**
 * ATAK's own roles, as ATAK 5.6 names them. A role a contact claims comes from the network, so only these are recorded
 * (owner decision 7).
 */
object Roles {
    val ATAK = listOf("HQ", "Team Lead", "Team Member", "Forward Observer", "RTO", "Sniper", "Medic", "K9")

    /**
     * The roles Send to… offers and the admin may name, in Send to…'s order, HQ first. Not Team Member: it is ATAK's
     * default role, so a send to it reaches nearly every phone (owner decision 9).
     */
    val OFFERED = ATAK - "Team Member"

    /** The most phones one role send reaches, and so the most a forced delete is sent to. */
    const val MAX_RECIPIENTS = 64

    /** Whether [text] is one of ATAK's roles, as a record of an earlier role send may hold. */
    fun isRole(text: String): Boolean = text in ATAK

    /** Whether [text] is a role Send to… offers. */
    fun isOffered(text: String): Boolean = text in OFFERED
}
