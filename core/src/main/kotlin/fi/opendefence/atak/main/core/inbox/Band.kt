package fi.opendefence.atak.main.core.inbox

/** How near an enemy report is, closest first. [OUT] is in no band: held for the picture, never listed or counted. */
enum class Band {
    /** Under [CLOSE_IN] from me. */
    CLOSE,

    /** Within my radius (owner question 5). */
    NEAR,

    /** In my unit's area. */
    AREA,
    OUT,
    ;

    fun closerThan(other: Band): Boolean = ordinal < other.ordinal

    companion object {
        const val CLOSE_IN = 500.0
        const val CLOSE_OUT = 600.0

        /** A report leaves NEAR past this many radii. */
        const val NEAR_OUT = 1.2

        /** Metres outside my unit's area before a report leaves AREA: 1 km around my unit's marks becomes 1.2 km. */
        const val AREA_OUT = 200.0

        /**
         * The band of a report [dMe] metres from me (null without a fix) and [dArea] metres outside my unit's area (0
         * inside it, null without an area), with my [radius] in metres, when it was in [previous] (null when new). A
         * report enters a band at its inner edge and leaves only past its margin, so GPS jitter never flips it. Without a
         * fix, CLOSE and NEAR pause: a report in one stays there until a fix tells otherwise.
         */
        fun band(
            dMe: Double?,
            dArea: Double?,
            radius: Int,
            previous: Band?,
        ): Band {
            val was = previous ?: OUT
            if (dMe == null && was.closerThan(AREA)) return was

            // In [band] if within its inner edge, or within its margin when it was in [band] or closer.
            fun holds(
                band: Band,
                d: Double?,
                inner: Double,
                outer: Double,
            ) = d != null && (d <= inner || (!band.closerThan(was) && d <= outer))
            return when {
                holds(CLOSE, dMe, CLOSE_IN, CLOSE_OUT) -> CLOSE
                holds(NEAR, dMe, radius.toDouble(), radius * NEAR_OUT) -> NEAR
                holds(AREA, dArea, 0.0, AREA_OUT) -> AREA
                else -> OUT
            }
        }
    }
}
