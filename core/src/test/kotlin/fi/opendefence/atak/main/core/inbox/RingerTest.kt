package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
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
}
