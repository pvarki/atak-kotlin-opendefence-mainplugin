package fi.opendefence.atak.main.core.symbol

/**
 * The marker tool's sides on one slider: our own leftmost, then the contacts on a threat scale in the APP-6 colours,
 * green, yellow and red. A mark is our own side's or a contact; Edit never moves it to the other.
 */
object Sides {
    /** The slider, left to right. */
    val SLIDER = listOf(Identity.FRIEND, Identity.NEUTRAL, Identity.UNKNOWN, Identity.HOSTILE)

    /** Where the tool opens, every time: a contact starts as unknown until the observer says otherwise. */
    val START = Identity.UNKNOWN

    /**
     * Whether [identity]'s marks are the ORBAT's units: only our own side's, each unit keeping one mark, which placing it
     * again moves. A contact never comes back as an own unit, so it never moves one.
     */
    fun picksUnits(identity: Identity): Boolean = identity == Identity.FRIEND

    /**
     * The sides the slider offers, left to right: every side while placing ([editing] null); in Edit of a mark of
     * [editing], a contact's three sides, and none for our own, so an own mark never turns into a contact.
     */
    fun offered(editing: Identity?): List<Identity> =
        when (editing) {
            null -> SLIDER
            Identity.FRIEND -> emptyList()
            else -> SLIDER - Identity.FRIEND
        }
}
