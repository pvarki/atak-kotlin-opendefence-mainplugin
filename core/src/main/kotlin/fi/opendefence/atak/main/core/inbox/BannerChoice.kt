package fi.opendefence.atak.main.core.inbox

/**
 * What the banner of an [Alert] shows, for a CLOSE, URGENT or NEAR one; a FEED or MY_MARK alert keeps its own banner,
 * and [None] is its answer here.
 */
sealed interface BannerChoice {
    /** The row the last offer named, which is still unread: the alert covers that one offer. */
    data object SingleLast : BannerChoice

    /** The first unread row of the alert's kind, the only one there is. */
    data class SingleFirst(
        val level: Level,
    ) : BannerChoice

    /** One banner for [count] unread rows of the alert's kind: 'n close enemy', 'n requests for you'. */
    data class Merged(
        val level: Level,
        val count: Int,
    ) : BannerChoice

    /** Nothing: what the alert was about was read meanwhile. */
    data object None : BannerChoice

    companion object {
        /**
         * The banner for an alert of [level] that covers [count] offers, once the gate fired it: [lastUnread] when the key of
         * the last offer is still an unread row, and how many unread rows there are of each kind ([close], [near],
         * [urgent]), counted now, as a sheet may have read some while the banner waited.
         */
        fun of(
            level: Level,
            count: Int,
            lastUnread: Boolean,
            close: Int,
            near: Int,
            urgent: Int,
        ): BannerChoice {
            val rows =
                when (level) {
                    Level.CLOSE -> close
                    Level.NEAR -> near
                    Level.URGENT -> urgent
                    Level.FEED, Level.MY_MARK -> return None
                }
            return when {
                count == 1 && lastUnread -> SingleLast
                rows == 1 -> SingleFirst(level)
                rows > 1 -> Merged(level, rows)
                else -> None
            }
        }
    }
}

/** An [Alert], when it came (elapsedRealtime, milliseconds) and the key of the last offer behind it. */
data class HeldAlert(
    val alert: Alert,
    val at: Long,
    val key: String?,
) {
    /**
     * The one of this and [other] to keep while the screen is busy: the stronger [Level], as the [AlertGate] ranks
     * them; the newer on a tie ([other] when both came at the same time).
     */
    fun against(other: HeldAlert): HeldAlert =
        when {
            other.alert.level > alert.level -> other
            other.alert.level < alert.level -> this
            other.at >= at -> other
            else -> this
        }
}
