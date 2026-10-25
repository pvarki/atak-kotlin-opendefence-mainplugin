package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RingerTest {
    @Test
    fun `a buzz vibrates with the ringer on sound or vibrate`() {
        assertTrue(Ringer.SOUND.buzzes)
        assertTrue(Ringer.VIBRATE.buzzes)
    }

    @Test
    fun `a phone set to silent stays still`() {
        assertFalse(Ringer.SILENT.buzzes)
    }

    @Test
    fun `a ringer that cannot be read keeps the phone still`() {
        assertFalse(Ringer.UNKNOWN.buzzes)
    }

    @Test
    fun `the ringer setting reads as AudioManager numbers it`() {
        assertEquals(Ringer.SILENT, Ringer.of(0))
        assertEquals(Ringer.VIBRATE, Ringer.of(1))
        assertEquals(Ringer.SOUND, Ringer.of(2))
        assertEquals(Ringer.UNKNOWN, Ringer.of(-1), "unset")
        assertEquals(Ringer.UNKNOWN, Ringer.of(3))
    }

    @Test
    fun `a close enemy's buzz is an alarm, which Do Not Disturb lets through, on sound or vibrate`() {
        assertEquals(Vibration.ALARM, Ringer.of(2).vibration(alarm = true))
        assertEquals(Vibration.ALARM, Ringer.of(1).vibration(alarm = true))
    }

    @Test
    fun `any other buzz is a notification, which Do Not Disturb keeps still`() {
        assertEquals(Vibration.NOTIFICATION, Ringer.of(2).vibration(alarm = false))
        assertEquals(Vibration.NOTIFICATION, Ringer.of(1).vibration(alarm = false))
    }

    @Test
    fun `silent, or Do Not Disturb for alarms only or nothing, which sets it silent, keeps every buzz still`() {
        listOf(true, false).forEach { alarm ->
            assertEquals(Vibration.NONE, Ringer.of(0).vibration(alarm))
            assertEquals(Vibration.NONE, Ringer.of(-1).vibration(alarm), "unreadable")
        }
    }
}
