package fi.opendefence.atak.main.core.inbox

/** What may interrupt, weakest first (owner question 3): an urgent request that needs me, or a CLOSE enemy. */
enum class Level {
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

/** What the gate lets through: [action], for the strongest [level] offered, covering [count] offers (0 when held). */
data class Alert(
    val action: Action,
    val level: Level,
    val count: Int,
)

/**
 * Keeps interruptions rare. At most one per [WINDOW_MS]: offers within a window are held, the strongest winning, and
 * fire as one merged alert ('3 close enemy') once [due] at its end. Nothing for [GRACE_MS] after start-up, while a sync
 * fills the map; then at most one alert for all of it, a banner without a buzz. No buzz turns a buzz into a banner.
 * Times are monotonic milliseconds (elapsedRealtime), so changing the clock changes nothing. Not thread-safe.
 */
class AlertGate(
    /** When ODMain started, elapsedRealtime. */
    private val startedAt: Long,
) {
    private var windowEnd: Long? = null
    private var held: Level? = null
    private var count = 0
    private var fromGrace = false

    /** Offers an alert of [level] at [now]; [quiet] while No buzz is on. */
    fun offer(
        level: Level,
        now: Long,
        quiet: Boolean,
    ): Alert {
        held = held?.let { maxOf(it, level) } ?: level
        count++
        if (grace(now)) fromGrace = true
        return due(now, quiet) ?: Alert(Action.NONE, level, 0)
    }

    /** The alert held, if its window or the grace is over at [now]: then it fires, and a new window starts. */
    fun due(
        now: Long,
        quiet: Boolean,
    ): Alert? {
        val level = held ?: return null
        if (grace(now) || windowEnd?.let { now < it } == true) return null
        val alert = Alert(if (quiet || fromGrace) Action.BANNER_ONLY else Action.BUZZ_AND_BANNER, level, count)
        windowEnd = now + WINDOW_MS
        held = null
        count = 0
        fromGrace = false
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
