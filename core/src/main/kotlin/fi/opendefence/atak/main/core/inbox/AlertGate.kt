package fi.opendefence.atak.main.core.inbox

/**
 * What may interrupt, weakest first: something new in a feed, a change to a mark of mine, an enemy near me or in my
 * unit's area, an urgent request that needs me, or a CLOSE enemy. A merged alert names the strongest.
 */
enum class Level {
    FEED,
    MY_MARK,
    NEAR,
    URGENT,
    CLOSE,
}

/** What an interruption does. Never a sound, an Android notification or a screen wake. */
enum class Action {
    /** The long-short-long vibration and the silent banner. */
    BUZZ_AND_BANNER,

    /** The banner alone: No buzz is on, or the start-up summary. */
    BANNER_ONLY,

    /** Held: nothing now. */
    NONE,
}

/**
 * What the gate lets through: [action], for the strongest [level] offered, covering [count] offers (0 when held);
 * [alarm] when its buzz is a close enemy's, which vibrates through Do Not Disturb.
 */
data class Alert(
    val action: Action,
    val level: Level,
    val count: Int,
    val alarm: Boolean = false,
)

/**
 * Keeps interruptions rare. At most one per [WINDOW_MS]: offers within a window are held, the strongest winning, and
 * fire as one merged alert ('3 close enemy') once [due] at its end; it buzzes when any offer held asked for a buzz,
 * as an alarm only when a close enemy asked.
 * Nothing for [GRACE_MS] after start-up, while a sync fills the map; then at most one alert for all of it, a banner
 * without a buzz. No buzz turns a buzz into a banner. Times are monotonic milliseconds (elapsedRealtime), so changing
 * the clock changes nothing. Not thread-safe.
 */
class AlertGate(
    /** When ODMain started, elapsedRealtime. */
    private val startedAt: Long,
) {
    private var windowEnd: Long? = null
    private var held: Level? = null
    private var count = 0
    private var fromGrace = false
    private var buzz = false
    private var alarm = false

    /** Offers an alert of [level] at [now]; [quiet] while No buzz is on; [banner] when it asks for no buzz. */
    fun offer(
        level: Level,
        now: Long,
        quiet: Boolean,
        banner: Boolean = false,
    ): Alert {
        held = held?.let { maxOf(it, level) } ?: level
        count++
        if (!banner) {
            buzz = true
            if (level == Level.CLOSE) alarm = true
        }
        if (grace(now)) fromGrace = true
        return due(now, quiet) ?: Alert(Action.NONE, level, 0)
    }

    /** Offers an alert of [level] as the Alerts sheet sets it, [delivery]: nothing at all, null, when it is list only. */
    fun offer(
        level: Level,
        delivery: Delivery,
        now: Long,
        quiet: Boolean,
    ): Alert? = if (delivery == Delivery.LIST) null else offer(level, now, quiet, banner = delivery == Delivery.BANNER)

    /** The alert held, if its window or the grace is over at [now]: then it fires, and a new window starts. */
    fun due(
        now: Long,
        quiet: Boolean,
    ): Alert? {
        val level = held ?: return null
        if (grace(now) || windowEnd?.let { now < it } == true) return null
        val buzzes = !quiet && !fromGrace && buzz
        val alert = Alert(if (buzzes) Action.BUZZ_AND_BANNER else Action.BANNER_ONLY, level, count, buzzes && alarm)
        windowEnd = now + WINDOW_MS
        held = null
        count = 0
        fromGrace = false
        buzz = false
        alarm = false
        return alert
    }

    /** Whether an alert waits for [due]. */
    val holding: Boolean get() = held != null

    private fun grace(now: Long) = now - startedAt < GRACE_MS

    companion object {
        const val WINDOW_MS = 10_000L
        const val GRACE_MS = 20_000L
    }
}
