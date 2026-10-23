package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.FeedHistory

/**
 * Timeline history, this phone's own choice of how far back Timelines reach, and so how far back they read my feeds'
 * history from TAK Server: 24 hours, 3 days or 7 days, [DEFAULT] 7 days. A day never reads past the background reads
 * ([FeedPoll]); the longest is the request bound, [FeedHistory.MAX_SECAGO], the ceiling of every read. Kept in a local
 * preference as [text] writes it, which a preference import can set, so [parse] reads it strictly. Never sent anywhere.
 */
enum class TimelineHistory(
    /** How far back, in hours. */
    val hours: Int,
) {
    DAY(24),
    THREE_DAYS(72),
    WEEK((FeedHistory.MAX_SECAGO / 3_600).toInt()),
    ;

    /** How far back, in seconds. */
    val seconds: Long get() = hours * 3_600L

    /** How far back, in milliseconds. */
    val ms: Long get() = seconds * 1_000

    /** As the preference keeps it: its hours. */
    val text: String get() = hours.toString()

    companion object {
        /** Until the user sets one: the whole week Timelines can show. */
        val DEFAULT = WEEK

        /** What [text] keeps: exactly one choice's hours, nothing around them; anything else, or none, is [DEFAULT]. */
        fun parse(text: String?): TimelineHistory = entries.firstOrNull { it.text == text } ?: DEFAULT
    }
}
