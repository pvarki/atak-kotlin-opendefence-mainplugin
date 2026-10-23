package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StillnessTest {
    private val ran = ArrayList<String>()

    private fun Stillness.wait(name: String) = whenStill { ran += name }

    @Test
    fun `what waits runs at once on still lanes, and once`() {
        val lanes = Stillness()
        assertTrue(lanes.still)
        lanes.wait("read")
        assertEquals(listOf("read"), ran)
        lanes.settled()
        assertEquals(listOf("read"), ran, "once")
    }

    @Test
    fun `a swipe holds it until the finger is off and the fling has settled`() {
        val lanes = Stillness()
        lanes.down()
        lanes.moved()
        lanes.wait("read")
        assertFalse(lanes.still)
        lanes.settled()
        assertEquals(emptyList(), ran, "a finger held still on the lanes")
        lanes.up()
        assertFalse(lanes.still, "a fling may follow")
        lanes.moved()
        lanes.moved()
        assertEquals(emptyList(), ran, "flinging")
        lanes.settled()
        assertEquals(listOf("read"), ran)
        assertTrue(lanes.still)
    }

    @Test
    fun `a pinch holds it as long as any finger is on the lanes`() {
        val lanes = Stillness()
        lanes.down()
        lanes.wait("read")
        lanes.moved()
        lanes.settled()
        assertEquals(emptyList(), ran, "two fingers still apart")
        lanes.up()
        lanes.settled()
        assertEquals(listOf("read"), ran)
    }

    @Test
    fun `a later wait takes the place of the one before`() {
        val lanes = Stillness()
        lanes.down()
        lanes.wait("first")
        lanes.wait("second")
        lanes.up()
        lanes.settled()
        assertEquals(listOf("second"), ran)
    }

    @Test
    fun `a tap that moves nothing still waits a moment for a fling`() {
        val lanes = Stillness()
        lanes.down()
        lanes.up()
        lanes.wait("read")
        assertEquals(emptyList(), ran)
        lanes.settled()
        assertEquals(listOf("read"), ran)
    }
}
