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
    fun `the cards UAVOps hides on its map are no marks, its routes and corridors stay`() {
        listOf("quo", "asg", "dec").forEach { assertTrue(Incoming.isHiddenCard(it), it) }
        listOf("mis", "cor", "tm", "DEC", null, "").forEach { assertFalse(Incoming.isHiddenCard(it), "$it") }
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

    @Test
    fun `the event gate lets through what the Inbox holds or may take, and stops the rest early`() {
        fun passes(
            type: String = "a-f-G",
            how: String? = "h-g-i-g-o",
            held: Boolean = false,
            back: Boolean = false,
            removed: Boolean = false,
            catchUp: Boolean = false,
            imported: Boolean = false,
            device: Boolean = false,
        ) = Incoming.passes(type, how, held, back, removed, catchUp, imported, device)
        assertFalse(passes(), "a friendly point of this phone's")
        assertTrue(passes(imported = true), "a mark someone placed")
        assertFalse(passes(imported = true, device = true), "a device's position")
        assertFalse(passes(imported = true, how = "m-g"), "a machine's track")
        assertTrue(passes(catchUp = true), "what Data Sync fetched after offline time")
        assertTrue(passes(type = "a-h-G"), "an enemy candidate, from anywhere")
        assertTrue(passes(held = true, removed = true), "an item held, even removed")
        assertTrue(passes(back = true), "ATAK's put-back of one the seen log holds")
        assertFalse(passes(type = "a-h-G", removed = true), "a removal of an item not held")
        assertFalse(passes(type = "b-t-f", imported = true), "chat")
    }
}
