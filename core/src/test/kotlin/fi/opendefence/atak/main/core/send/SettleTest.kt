package fi.opendefence.atak.main.core.send

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettleTest {
    private val settle = Settle()

    @Test
    fun `held sends wait 15 s of connection`() {
        assertFalse(settle.due(true, 0))
        assertFalse(settle.due(true, 14_999))
        assertTrue(settle.due(true, 15_000))
        assertTrue(settle.due(true, 20_000))
    }

    @Test
    fun `a break starts the wait again`() {
        assertFalse(settle.due(true, 0))
        assertTrue(settle.due(true, 15_000))
        assertFalse(settle.due(false, 16_000))
        assertFalse(settle.due(true, 17_000))
        assertTrue(settle.due(true, 32_000))
    }

    @Test
    fun `nothing goes while no server is connected`() {
        assertFalse(settle.due(false, 0))
        assertFalse(settle.due(false, 60_000))
    }
}
