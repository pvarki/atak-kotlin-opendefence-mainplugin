package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.relevance.distanceMeters

/** A line at the top of the Inbox, each shown only while true, so an empty list never reads as all clear. */
enum class StatusLine {
    /** No position: CLOSE and NEAR pause, and nobody checked what is near. */
    NO_FIX,

    /** The position is not from GPS: set by hand, or the last one kept since GPS was lost. */
    NO_GPS,

    /** No TAK server is connected, so new reports cannot arrive. */
    OFFLINE,
}

object InboxStatus {
    /** The status lines for my position [me] (null without a fix), while [offline]. */
    fun lines(
        me: Fix?,
        offline: Boolean,
    ): List<StatusLine> =
        listOfNotNull(
            StatusLine.NO_FIX.takeIf { me?.point?.valid != true },
            StatusLine.NO_GPS.takeIf { me?.point?.valid == true && me.noGps },
            StatusLine.OFFLINE.takeIf { offline },
        )

    /**
     * Whether my position [me] is a fix from GPS, so an empty list may say nothing new is near. A position set by hand,
     * or kept since GPS was lost, still gives distances, but nobody checked what is near it.
     */
    fun checked(me: Fix?): Boolean = me?.point?.valid == true && !me.noGps
}

/**
 * Whether this device reaches a TAK server, on a monotonic clock: offline from the first check that finds a server
 * set up but none connected. A device with no server set up is never offline.
 */
class Connection {
    private var since: Long? = null

    /** The check at [now]; how long it was offline, when this check ends that, else null. */
    fun update(
        configured: Boolean,
        connected: Boolean,
        now: Long,
    ): Long? {
        val was = offlineFor(now)
        since = if (configured && !connected) since ?: now else null
        return was.takeIf { since == null }
    }

    /** How long it has been offline at [now], or null while connected. */
    fun offlineFor(now: Long): Long? = since?.let { (now - it).coerceAtLeast(0) }
}

/** Which points a fit on the map takes, so one stray mark cannot zoom the map out until symbols are unreadable. */
object Fit {
    const val MAX_FROM_MIDDLE = 10_000.0

    /** The valid [points] within [MAX_FROM_MIDDLE] of their middle, the median latitude and longitude. */
    fun points(points: List<Point>): List<Point> {
        val valid = points.filter { it.valid }
        if (valid.isEmpty()) return valid
        val lat = valid.map { it.lat }.sorted()[valid.size / 2]
        val lon = valid.map { it.lon }.sorted()[valid.size / 2]
        return valid.filter { distanceMeters(lat, lon, it.lat, it.lon) <= MAX_FROM_MIDDLE }
    }
}
