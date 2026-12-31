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
    fun `the DTG is DDHHMMMONYY`() {
        assertEquals("161605OCT26", dtgOf(2026, 10, 16, 16, 5))
        assertEquals("010000JAN00", dtgOf(2000, 1, 1, 0, 0))
        assertEquals("312359DEC99", dtgOf(1999, 12, 31, 23, 59))
        assertFailsWith<IllegalArgumentException> { dtgOf(2026, 13, 1, 0, 0) }
    }

    @Test
    fun `a title splits into its stamp and its name`() {
        assertEquals("161605OCT26" to "PANSSARI", splitStamp("161605OCT26-PANSSARI"))
        assertEquals("161605OCT26" to "-2", splitStamp("161605OCT26--2"))
        assertEquals("161605BOCT2026" to "PANSSARI", splitStamp("161605BOCT2026-PANSSARI"), "ODMain's own, with its zone letter")
        assertEquals("161605OCT2026" to "PANSSARI", splitStamp("161605OCT2026-PANSSARI"), "no letter")
        assertEquals("161605COCT2026" to "PANSSARI", splitStamp("161605COCT2026-PANSSARI"))
        assertEquals("301430ZDEC26" to "X", splitStamp("301430ZDEC26-X"), "another client's, UTC")
        listOf("PANSSARI", "161605OCT26-", "161605XYZ26-PANSSARI", "16160OCT26-PANSSARI", "x161605OCT26-PANSSARI")
            .forEach { assertEquals(null to it, splitStamp(it), it) }
        listOf(
            "161605JOCT2026-PANSSARI", // no zone letter J
            "161605OCT202-PANSSARI",
            "161605OCT20266-PANSSARI",
            "161605CCOCT2026-PANSSARI", // two letters
        ).forEach { assertEquals(null to it, splitStamp(it), "all name: $it") }
        listOf("161605OCT26 PANSSARI", "161605oct26-PANSSARI", "161605Oct26 PANSSARI", "161605OCT26_PANSSARI", "161605boct2026-PANSSARI")
            .forEach { assertEquals(null to it, splitStamp(it), "only the loose form: $it") }
    }

    @Test
    fun `a loose title takes a stamp in any case, or a space after it`() {
        assertEquals("161605OCT26" to "PANSSARI", splitStamp("161605OCT26-PANSSARI", loose = true))
        assertEquals("161605OCT26" to "PANSSARI", splitStamp("161605OCT26 PANSSARI", loose = true))
        assertEquals("161605boct2026" to "PANSSARI", splitStamp("161605boct2026 PANSSARI", loose = true))
        assertEquals("010203jan27" to "  BMP", splitStamp("010203jan27-  BMP", loose = true))
        listOf("161605OCT26", "161605OCT26-", "161605OCT26_A", "1622OCT26-A", "X161605OCT26-A")
            .forEach { assertEquals(null to it, splitStamp(it, loose = true), it) }
    }

    @Test
    fun `a title shows its name after the stamp, or a diamond when it has none`() {
        assertEquals("T-72", titleOf("171242OCT26-T-72"))
        assertEquals("T-72", titleOf("171242BOCT2026-T-72"))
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
