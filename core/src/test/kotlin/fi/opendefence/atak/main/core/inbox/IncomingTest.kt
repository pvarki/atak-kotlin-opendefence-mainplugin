package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IncomingTest {
    @Test
    fun `marks people placed come in`() {
        listOf(
            "a-h-G-U-C-A" to "h-g-i-g-o",
            "a-f-G-U-C" to "h-e",
            "a-n-G" to null,
            "u-d-r" to "h-e",
            "u-d-f" to "h-e",
            "b-m-r" to "h-e",
            "b-m-p-s-m" to "h-g-i-g-o",
            "b-m-p-w" to "h-e",
            "b-r-f-h-c" to "h-g-i-g-o",
        ).forEach { (type, how) -> assertTrue(Incoming.isMark(type, how), "$type $how") }
    }

    @Test
    fun `machine tracks, chat, alarms, files, tasks, answers and anything else never do`() {
        listOf(
            "a-f-G-U-C" to "m-g",
            "a-h-A" to "m-r",
            "b-t-f" to "h-g-i-g-o",
            "b-a-o-tbl" to "h-e",
            "b-f-t-r" to "h-e",
            "t-x-m-c" to "h-g-i-g-o",
            "y-a-r" to "h-e",
            "b-i-x-i" to "h-e",
            "b-r-f-h-c-x" to "h-e",
            "b-m-r-x" to "h-e",
            "a-" to "h-e",
            "u-d" to "h-e",
            "a h" to "h-e",
            "" to null,
        ).forEach { (type, how) -> assertFalse(Incoming.isMark(type, how), "$type $how") }
    }

    @Test
    fun `devices found stay out, the oldest forgotten over the cap`() {
        val devices = NotMarks()
        repeat(NotMarks.MAX) { devices.add("ANDROID-$it") }
        devices.add("ANDROID-0")
        assertTrue("ANDROID-0" in devices && "ANDROID-1999" in devices, "again: no change")
        devices.add("ANDROID-new")
        assertFalse("ANDROID-0" in devices, "the oldest goes")
        assertTrue("ANDROID-1" in devices && "ANDROID-new" in devices)
        assertFalse("odmain-1" in devices)
    }
}
