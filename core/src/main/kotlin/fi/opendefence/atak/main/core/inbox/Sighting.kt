package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status

/**
 * One copy of a map item as the Inbox reads it, copied by `:app` from ATAK. Nothing here is trusted: a received mark's
 * values come from the network.
 */
data class Sighting(
    val uid: String,
    /**
     * From [Identity.fromCotType]: hostile (also suspect, joker and faker), unknown (also pending), or what it is now;
     * null when its type and code do not tell, or disagree. Colour is never identity.
     */
    val identity: Identity?,
    /** Its APP-6D code, from `<__milicon>` or ATAK's `milsym`, in version 10 whichever version the item held. */
    val sidc: String? = null,
    val cotType: String,
    val points: List<Point>,
    /** An area, not a line. */
    val closed: Boolean = false,
    /** The event's start or time, epoch milliseconds: the sender's word. */
    val observedAt: Long,
    /** When this device received this copy, epoch milliseconds. */
    val receivedAt: Long,
    val status: Status = Status.PRESENT,
    val count: Int? = null,
    val echelon: Echelon? = null,
    val activity: Activity? = null,
    /** The ORBAT (order of battle) unit of who reported it: a validated `__odmain` `u`. */
    val reporterUnit: String? = null,
    /** Its title on the map, raw. */
    val title: String? = null,
    /**
     * This device made or sent this copy ([OwnSends.origin]): one of my marks, in the [SentSet], or a new item ATAK
     * added naming this device its author. Never from `__odmain` `o`, a callsign, or the parent uid of a report the
     * Inbox holds, of an import, or of what ATAK saved, which any sender can set to hide an alert.
     */
    val mine: Boolean = false,
) {
    val shape: Shape get() = Shape(points, closed)

    /** Hostile or unknown: what the Inbox counts. */
    val enemy: Boolean get() = identity == Identity.HOSTILE || identity == Identity.UNKNOWN

    /** The earlier of when it was observed and received, so a clock ahead on the sender can never keep it fresh. */
    val time: Long get() = minOf(observedAt, receivedAt)

    /** Whether this is [other] received again: the same time, place and state. */
    fun sameAs(other: Sighting): Boolean = copy(receivedAt = other.receivedAt) == other

    companion object {
        private const val ENEMY_ATOMS = "hsjkup"
        private const val SIDC_LENGTH = 20
        private const val LAND_UNIT = "10"

        /**
         * Whether a map item of CoT [type] may be an enemy report, checked before anything is copied, so a flood of
         * friendly positions stops here: a hostile, suspect, joker, faker, unknown or pending point, or a drawn shape or
         * control point, which needs an APP-6D identity besides. A known uid is read whatever its type, to see it turn.
         */
        fun isCandidate(type: String): Boolean =
            (type.length >= 3 && type.startsWith("a-") && type[2] in ENEMY_ATOMS && (type.length == 3 || type[3] == '-')) ||
                type.startsWith("u-d-") ||
                type == "b-m-p-s-m"

        /** The status in a 20-digit APP-6D code: anticipated or destroyed; anything else, or no code, is present. */
        fun statusOf(sidc: String?): Status {
            val digit = sidc?.takeIf(::isCode)?.get(6)
            return Status.entries.firstOrNull { it != Status.PRESENT && it.sidc == digit } ?: Status.PRESENT
        }

        /** A land unit's echelon from its 20-digit APP-6D code; null for anything else. */
        fun echelonOf(sidc: String?): Echelon? {
            val code = sidc?.takeIf { isCode(it) && it.substring(4, 6) == LAND_UNIT } ?: return null
            return Echelon.entries.firstOrNull { it.sidc == code.substring(8, 10) }
        }

        private fun isCode(text: String) = text.length == SIDC_LENGTH && text.all { it in '0'..'9' }
    }
}
