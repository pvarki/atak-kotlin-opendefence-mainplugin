package fi.opendefence.atak.main.core.send

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettleTest {
    private val watch = LinkWatch()

    // Each second from [from] to [to], monotonic milliseconds, as the map's thread ticks; whether held sends go at the last.
    private fun ticks(
        from: Long,
        to: Long,
        connected: Boolean = true,
    ): Boolean {
        var due = false
        for (now in from..to step 1_000) due = Settle.due(watch.at(connected, now))
        return due
    }

    @Test
    fun `held sends wait 15 s of connection`() {
        assertFalse(ticks(0, 14_000))
        assertTrue(ticks(15_000, 15_000))
        assertTrue(ticks(16_000, 20_000))
    }

    @Test
    fun `a break starts the wait again`() {
        assertTrue(ticks(0, 15_000))
        assertFalse(ticks(16_000, 16_000, connected = false))
        assertFalse(ticks(17_000, 31_000))
        assertTrue(ticks(32_000, 32_000))
    }

    @Test
    fun `a gap between ticks hides a break, so the wait starts again`() {
        assertTrue(ticks(0, 20_000))
        assertFalse(Settle.due(watch.at(true, 30_000)), "the phone slept: the server may have dropped and come back")
        assertFalse(ticks(31_000, 44_000))
        assertTrue(ticks(45_000, 45_000))
    }

    @Test
    fun `nothing goes while no server is connected`() {
        assertFalse(Settle.due(null))
        assertFalse(ticks(0, 60_000, connected = false))
    }
}
