package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpotPulseTest {
    @Test
    fun `it shows for a few seconds, then is gone`() {
        assertTrue(SpotPulse.showing(0))
        assertTrue(SpotPulse.showing(SpotPulse.MS - 1))
        assertFalse(SpotPulse.showing(SpotPulse.MS))
        assertFalse(SpotPulse.showing(-1))
        assertTrue(SpotPulse.MS in 3_000L..5_000L)
    }

    @Test
    fun `the held ring stays whole, then fades out at the end`() {
        assertEquals(1f, SpotPulse.held(0))
        assertEquals(1f, SpotPulse.held(SpotPulse.MS - SpotPulse.FADE_MS - 1))
        assertEquals(0.5f, SpotPulse.held(SpotPulse.MS - SpotPulse.FADE_MS / 2), 0.01f)
        assertEquals(0f, SpotPulse.held(SpotPulse.MS))
        assertEquals(0f, SpotPulse.held(-5))
    }

    @Test
    fun `rings spread from it one after another, fast at first, and fade as they go`() {
        assertEquals(listOf(Wave(0f, 1f)), SpotPulse.waves(0))
        val half = SpotPulse.waves(SpotPulse.PULSE_MS / 2).single()
        assertEquals(0.75f, half.spread, 0.01f) // past halfway at half the time
        assertEquals(0.5f, half.alpha, 0.01f)
        assertEquals(1, SpotPulse.waves(SpotPulse.PULSE_MS).size, "the first done as the second starts")
        assertEquals(0f, SpotPulse.waves(SpotPulse.PULSE_MS).single().spread)
        val starts = (0 until SpotPulse.MS step 10).count { t -> SpotPulse.waves(t).any { it.spread == 0f } }
        assertEquals(SpotPulse.PULSES, starts)
        assertTrue(SpotPulse.waves(SpotPulse.PULSES * SpotPulse.PULSE_MS).isEmpty())
        assertTrue(SpotPulse.waves(SpotPulse.MS).isEmpty())
    }

    @Test
    fun `with animations off, only the held ring`() {
        assertTrue(SpotPulse.waves(0, moving = false).isEmpty())
        assertEquals(1f, SpotPulse.held(SpotPulse.PULSE_MS))
    }
}
