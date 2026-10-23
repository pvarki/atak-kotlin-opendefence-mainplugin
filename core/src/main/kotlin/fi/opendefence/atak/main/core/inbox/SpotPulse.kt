package fi.opendefence.atak.main.core.inbox

/** A ring of a [SpotPulse]: how far it has [spread], 0 at the held ring to 1 at its widest, and its [alpha], 0 to 1. */
data class Wave(
    val spread: Float,
    val alpha: Float,
)

/**
 * How the brief mark over the map at an item not on the map looks as time goes by, so the eye finds the place a fly
 * landed on: a ring held there, [held], fading out over its last [FADE_MS], and [PULSES] rings that spread from it and
 * fade, [PULSE_MS] apart ([waves]); all gone after [MS]. Where the phone has animations off, the held ring alone. Times
 * are milliseconds since it appeared. `:app` draws it on a view over the map: it adds nothing to the map, so there is
 * nothing to share, save or send.
 */
object SpotPulse {
    /** How long it shows. */
    const val MS = 5_000L

    /** How long a ring takes to spread, and how far apart rings start. */
    const val PULSE_MS = 1_200L

    /** How many rings spread. */
    const val PULSES = 3

    /** How long the held ring takes to fade at the end. */
    const val FADE_MS = 500L

    /** Whether it still shows [elapsed] after it appeared. */
    fun showing(elapsed: Long): Boolean = elapsed in 0 until MS

    /** The held ring's alpha [elapsed] after it appeared: whole, then fading over the last [FADE_MS]; 0 once gone. */
    fun held(elapsed: Long): Float =
        when {
            !showing(elapsed) -> 0f
            elapsed < MS - FADE_MS -> 1f
            else -> (MS - elapsed).toFloat() / FADE_MS
        }

    /**
     * The rings spreading [elapsed] after it appeared, each fast at first and slowing as it fades; none where [moving]
     * is false, as with the phone's animations off.
     */
    fun waves(
        elapsed: Long,
        moving: Boolean = true,
    ): List<Wave> {
        if (!moving || !showing(elapsed)) return emptyList()
        return (0 until PULSES).mapNotNull { i ->
            val t = (elapsed - i * PULSE_MS).toFloat() / PULSE_MS
            if (t < 0f || t >= 1f) return@mapNotNull null
            val left = 1f - t
            Wave(1f - left * left, left)
        }
    }
}
