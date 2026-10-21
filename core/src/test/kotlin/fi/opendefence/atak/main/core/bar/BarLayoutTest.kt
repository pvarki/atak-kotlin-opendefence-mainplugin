package fi.opendefence.atak.main.core.bar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BarLayoutTest {
    // A button's icon and name at 12 sp, font 1.0, measured on the 420 dpi emulator.
    private val content = 48

    @Test
    fun `upright, a row as wide as the map less 16 dp each side, just above the self box in the corner`() {
        // The emulator upright: 1080 × 2209 px of map at 420 dpi.
        val place = BarLayout.place(411, 841, 3, content, landscape = false, selfBoxInCorner = true)
        assertEquals(
            BarPlace(rail = false, width = 379, height = 64, button = 56, bottom = 64, side = 16, cards = 136, cardsEnd = 0, card = 387),
            place,
        )
    }

    @Test
    fun `with the self box off the map, the row sits just above the scale bar`() {
        // A phone upright, with ATAK's bottom bar under the map: 1080 × 1991 px at 450 dpi.
        val place = BarLayout.place(384, 707, 3, content, landscape = false, selfBoxInCorner = false)
        assertEquals(26, place.bottom)
        assertEquals(26 + 64 + 8, place.cards)
        assertEquals(352, place.width)
    }

    @Test
    fun `a row's size does not depend on its buttons`() {
        assertEquals(
            BarLayout.place(384, 707, 1, content, landscape = false, selfBoxInCorner = false),
            BarLayout.place(384, 707, 5, content, landscape = false, selfBoxInCorner = false),
        )
    }

    @Test
    fun `a row grows with content taller than its buttons, and the cards with it`() {
        // A large font: the name alone is 30 dp.
        val place = BarLayout.place(411, 841, 3, 64, landscape = false, selfBoxInCorner = true)
        assertEquals(64, place.button)
        assertEquals(64 + 8, place.height)
        assertEquals(64 + 72 + 8, place.cards)
    }

    @Test
    fun `a map not laid out yet gets a row of no width`() {
        assertEquals(0, BarLayout.place(0, 0, 3, content, landscape = false, selfBoxInCorner = true).width)
    }

    @Test
    fun `with no bar, the cards keep their place and the full width`() {
        val upright = BarLayout.place(411, 841, 0, 0, landscape = false, selfBoxInCorner = true)
        assertEquals(
            BarPlace(rail = false, width = 0, height = 0, button = 0, bottom = 0, side = 0, cards = 96, cardsEnd = 0, card = 387),
            upright,
        )
        val onItsSide = BarLayout.place(432, 363, 0, 0, landscape = true, selfBoxInCorner = true)
        assertEquals(
            BarPlace(rail = false, width = 0, height = 0, button = 0, bottom = 0, side = 0, cards = 96, cardsEnd = 0, card = 400),
            onItsSide,
        )
    }

    @Test
    fun `on its side, a rail at the right edge, 64 dp buttons, the cards at their height in the room beside it`() {
        // The emulator on its side: 2272 × 954 px of map.
        val place = BarLayout.place(865, 363, 3, content, landscape = true, selfBoxInCorner = true)
        assertEquals(
            BarPlace(
                rail = true,
                width = 88,
                height = 3 * 64 + 8,
                button = 64,
                bottom = 64,
                side = 16,
                cards = 96,
                cardsEnd = 104,
                card = 400,
            ),
            place,
        )
    }

    @Test
    fun `beside an ATAK pane, a card takes the room left of the rail less 12 dp each side`() {
        val place = BarLayout.place(432, 363, 3, content, landscape = true, selfBoxInCorner = true)
        assertEquals(432 - 104 - 24, place.card)
        assertEquals(0, BarLayout.place(120, 363, 3, content, landscape = true, selfBoxInCorner = true).card)
    }

    @Test
    fun `the A35 on its side fits three 64 dp buttons above its scale bar`() {
        // 2215 × 855 px of map at 450 dpi, ATAK's bottom bar under it.
        val place = BarLayout.place(788, 304, 3, content, landscape = true, selfBoxInCorner = false)
        assertEquals(64, place.button)
        assertEquals(26, place.bottom)
        assertTrue(place.bottom + place.height <= 304 - BarLayout.TOOLBAR_DP)
    }

    @Test
    fun `a rail's buttons shrink to share the room under the toolbar band`() {
        val place = BarLayout.place(865, 363, 4, content, landscape = true, selfBoxInCorner = true)
        assertEquals((363 - 72 - 64 - 8) / 4, place.button)
        assertEquals(64, place.bottom)
    }

    @Test
    fun `a rail's button is never shorter than its content nor 44 dp, and never lower than ATAK's widgets`() {
        // Five buttons on the 450 dpi phone on its side: 198 dp of room is 39 dp a button.
        val tight = BarLayout.place(788, 304, 5, content, landscape = true, selfBoxInCorner = false)
        assertEquals(content, tight.button)
        assertEquals(26, tight.bottom, "the rail reaches into the toolbar band instead")
        val small = BarLayout.place(788, 304, 5, 30, landscape = true, selfBoxInCorner = false)
        assertEquals(44, small.button)
        for (buttons in 1..BarLayout.MAX_BUTTONS) {
            for (height in listOf(200, 304, 363, 600)) {
                val place = BarLayout.place(788, height, buttons, content, landscape = true, selfBoxInCorner = true)
                assertTrue(place.button >= content, "$buttons buttons, $height dp")
                assertEquals(64, place.bottom, "$buttons buttons, $height dp")
            }
        }
    }

    @Test
    fun `a rail counts at most five buttons`() {
        assertEquals(64 + 8, BarLayout.place(865, 363, 1, content, landscape = true, selfBoxInCorner = true).height)
        assertEquals(
            BarLayout.place(865, 363, 5, content, landscape = true, selfBoxInCorner = true),
            BarLayout.place(865, 363, 9, content, landscape = true, selfBoxInCorner = true),
        )
    }

    @Test
    fun `a wide card is 400 dp, or the map less 12 dp each side`() {
        assertEquals(400, BarLayout.place(480, 841, 3, content, landscape = false, selfBoxInCorner = true).card)
        assertEquals(387, BarLayout.place(411, 841, 3, content, landscape = false, selfBoxInCorner = true).card)
    }

    @Test
    fun `a map not laid out yet gets the full card width`() {
        assertEquals(400, BarLayout.place(0, 0, 3, content, landscape = true, selfBoxInCorner = true).card)
    }

    @Test
    fun `only bottom_bar and none take the self box off the map`() {
        assertFalse(BarLayout.selfBoxInCorner("bottom_bar"))
        assertFalse(BarLayout.selfBoxInCorner("none"))
        assertTrue(BarLayout.selfBoxInCorner("bottom_right"))
        assertTrue(BarLayout.selfBoxInCorner(null), "ATAK's default")
        assertTrue(BarLayout.selfBoxInCorner("BOTTOM_BAR"), "an unknown value keeps the bar clear of the corner")
    }

    @Test
    fun `a badge shows the count up to 99, and none for nothing`() {
        assertNull(BarLayout.badge(0))
        assertNull(BarLayout.badge(-3))
        assertEquals("1", BarLayout.badge(1))
        assertEquals("99", BarLayout.badge(99))
        assertEquals("99", BarLayout.badge(250))
    }
}
