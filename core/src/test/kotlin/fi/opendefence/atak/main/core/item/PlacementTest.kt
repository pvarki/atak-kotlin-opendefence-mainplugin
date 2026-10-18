package fi.opendefence.atak.main.core.item

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlacementTest {
    @Test
    fun `a longer swipe is a faster band`() {
        assertEquals(Speed.STATIONARY, Speed.forSwipe(10f, 40f, airborne = false))
        assertEquals(Speed.SLOW, Speed.forSwipe(40f, 40f, airborne = false))
        assertEquals(Speed.DRIVING_FAST, Speed.forSwipe(5000f, 40f, airborne = false))
        assertEquals(Speed.QUICK, Speed.forSwipe(100f, 40f, airborne = true))
        assertEquals(Speed.FASTMOVER, Speed.forSwipe(5000f, 40f, airborne = true))
        assertEquals(Speed.AIR_STATIONARY, Speed.forSwipe(-1f, 40f, airborne = true))
    }

    @Test
    fun `ground and air have their own bands`() {
        assertEquals(6, Speed.scale(airborne = false).size)
        assertEquals(5, Speed.scale(airborne = true).size)
        assertFalse(Speed.AIR_STATIONARY.moving)
    }

    @Test
    fun `the stamp is DDHHMMMONYY`() {
        assertEquals("161605OCT26-", placedStamp(2026, 10, 16, 16, 5))
        assertEquals("010000JAN00-", placedStamp(2000, 1, 1, 0, 0))
        assertEquals("312359DEC99-", placedStamp(1999, 12, 31, 23, 59))
        assertFailsWith<IllegalArgumentException> { placedStamp(2026, 13, 1, 0, 0) }
    }

    @Test
    fun `a title splits into its stamp and its name`() {
        assertEquals("161605OCT26-" to "PANSSARI", splitStamp("161605OCT26-PANSSARI"))
        assertEquals("161605OCT26-" to "-2", splitStamp("161605OCT26--2"))
        listOf("PANSSARI", "161605OCT26-", "161605XYZ26-PANSSARI", "16160OCT26-PANSSARI", "x161605OCT26-PANSSARI")
            .forEach { assertEquals(null to it, splitStamp(it), it) }
    }

    @Test
    fun `a title shows its name after the stamp, or a diamond when it has none`() {
        assertEquals("T-72", titleOf("171242OCT26-T-72"))
        assertEquals("T-72", titleOf("T-72"))
        assertEquals("◆", titleOf("171242OCT26-  "))
        assertEquals("◆", titleOf(" "))
        assertEquals("◆", titleOf(null))
    }

    @Test
    fun `a mark name is short and plain`() {
        assertTrue(isMarkName("2.JOUK"))
        assertFalse(isMarkName("x".repeat(25)))
        assertFalse(isMarkName("bad\u202Ename"))
        assertFalse(isMarkName("TJR \uD83D\uDE80"), "an emoji")
    }
}
