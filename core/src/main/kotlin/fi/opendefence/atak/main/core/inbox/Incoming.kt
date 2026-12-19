package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.isCotType

/**
 * What may arrive in the Inbox as a mark someone placed, checked on ATAK's event thread before anything
 * is copied: an `a-` point a person placed, not a machine (its `how` is not `m-*`); a drawing `u-d-*`, a route `b-m-r`,
 * a map point `b-m-p-*` or a CASEVAC 9-line `b-r-f-h-c`. Never chat, an alarm, a file transfer, an image, a task `t-*`,
 * a `y-*` answer, a machine track or any other type. A device's position is an `a-` point too: `:app` tells it apart
 * by ATAK's contacts, and [NotMarks] stops its next positions.
 */
object Incoming {
    /** Whether a map item of CoT [type], made [how], may be a mark someone placed. */
    fun isMark(
        type: String,
        how: String?,
    ): Boolean =
        isCotType(type) &&
            if (type.length > 2 && type.startsWith("a-")) {
                how?.startsWith("m-") != true
            } else {
                type.startsWith("u-d-") || type == "b-m-r" || type.startsWith("b-m-p-") || type == CASEVAC
            }

    /**
     * Whether an item whose UAVOps kind is [uavopsKind] is a card UAVOps carries on a point and hides on its map (a
     * quota `quo`, an assignment `asg` or a decline `dec`), so no mark. Routes and corridors show on the map and stay
     * marks.
     */
    fun isHiddenCard(uavopsKind: String?): Boolean =
        // UAVOps's own kinds, by name: the in-ATAK contract has no field for a hidden point.
        uavopsKind == "quo" || uavopsKind == "asg" || uavopsKind == "dec"

    private const val CASEVAC = "b-r-f-h-c"

    /**
     * Whether a map event of an item of CoT [type], made [how], goes on to the map's thread, decided on ATAK's event
     * thread so that a flood of positions stops before anything is copied: an item the Inbox [held], ATAK's put-back of
     * one the seen log holds ([back]), and, unless it was [removed], what Data Sync fetched after offline time
     * ([catchUp]), a mark [imported] from the network that is not a known [device], and an enemy candidate
     * ([Sighting.isCandidate]).
     */
    fun passes(
        type: String,
        how: String?,
        held: Boolean,
        back: Boolean,
        removed: Boolean,
        catchUp: Boolean,
        imported: Boolean,
        device: Boolean,
    ): Boolean = held || back || (!removed && (catchUp || (imported && !device && isMark(type, how)) || Sighting.isCandidate(type)))
}

/**
 * The uids found not to be marks: devices, whose positions arrive as `a-` points. `:app` asks ATAK's contacts on the
 * map's thread, and a device's next positions stop on the event thread, before anything is copied. At most [MAX], the
 * oldest out first. Thread-safe.
 */
class NotMarks {
    private val uids = LinkedHashSet<String>()

    @Synchronized
    fun add(uid: String) {
        if (uids.add(uid) && uids.size > MAX) uids.remove(uids.first())
    }

    @Synchronized
    operator fun contains(uid: String): Boolean = uid in uids

    companion object {
        const val MAX = 2_000
    }
}
