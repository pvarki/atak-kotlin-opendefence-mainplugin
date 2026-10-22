package fi.opendefence.atak.main.core.bar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BarLayoutTest {
    // The phone profile upright, 384 dp of map, font 1.15: Friendly, Observations and the Inbox as wide as they need, and
    // Echo after them; the narrowest each may get; the bar's height.
    private val three = listOf(63, 92, 63)
    private val threeLeast = listOf(48, 72, 44)
    private val four = three + 63
    private val fourLeast = threeLeast + 44
    private val tall = 58
    private val wide = 360 // a wide card on the 384 dp map

    // An ATAK pane open under the map: its handle at the middle of the map's bottom edge.
    private val handle = Box(left = 152, bottom = 0, right = 232, top = 33)

    @Test
    fun `the bar sits flush on the map's bottom edge, on ATAK's bottom bar, as wide as its buttons`() {
        assertEquals(BarPlace(bottom = 0, width = 226, cards = 96, card = 360), BarLayout.place(384, three, threeLeast, tall, wide, false))
        assertEquals(BarPlace(bottom = 0, width = 289, cards = 96, card = 360), BarLayout.place(384, four, fourLeast, tall, wide, false))
    }

    @Test
    fun `beside the self box in the corner, the bar stays flush, its buttons narrower where they would reach it`() {
        assertEquals(BarPlace(0, 226, 96, 360), BarLayout.place(384, three, threeLeast, tall, wide, selfBoxInCorner = true))
        assertEquals(BarPlace(0, 384 - 150, 96, 360), BarLayout.place(384, four, fourLeast, tall, wide, selfBoxInCorner = true))
    }

    @Test
    fun `a bar that cannot get narrow enough sits just above the self box, and the cards just above the bar`() {
        // Five buttons: Friendly would get 39 dp.
        val place = BarLayout.place(384, four + 63, fourLeast + 44, tall, wide, selfBoxInCorner = true)
        assertEquals(BarPlace(58 + 6, 352, 58 + 6 + tall + 8, 360), place)
    }

    @Test
    fun `on a narrow map, a bar that cannot get narrow enough beside the server icon fits the room above it`() {
        val place = BarLayout.place(288, four + 63, fourLeast + 44, tall, 264, selfBoxInCorner = false)
        assertEquals(20 + 6, place.bottom)
        assertEquals(288, place.width)
    }

    @Test
    fun `a map too narrow even for the narrowest bar gets it at its width, clear of the corner`() {
        assertEquals(BarPlace(64, 150, 64 + tall + 8, 126), BarLayout.place(150, three, threeLeast, tall, 126, selfBoxInCorner = true))
    }

    @Test
    fun `a button gets no narrower than its name at three quarters of its size, nor 44 dp`() {
        assertEquals(36 + 12, BarLayout.least(59), "Friendly: a 47 dp name")
        assertEquals(60 + 12, BarLayout.least(92), "Observations: an 80 dp name")
        assertEquals(44, BarLayout.least(45), "Inbox")
    }

    @Test
    fun `on its side the bar is the same, flush in the bottom-left corner`() {
        // The phone profile on its side: 788 dp of map.
        assertEquals(BarPlace(0, 289, 96, 400), BarLayout.place(788, four, fourLeast, tall, 400, selfBoxInCorner = true))
    }

    @Test
    fun `the cards lift above a bar taller than their place only where they would overlap it`() {
        // A large font: the bar is 92 dp tall, on the phone on its side.
        val big = 92
        assertEquals(big + 8, BarLayout.place(788, four, fourLeast, big, 400, selfBoxInCorner = false).cards)
        assertEquals(96, BarLayout.place(788, four, fourLeast, big, 200, selfBoxInCorner = false).cards, "a chip clear of the bar")
    }

    @Test
    fun `with an ATAK pane open under the map, a bar that would cover its handle sits just above it`() {
        assertEquals(BarPlace(33, 226, 33 + tall + 8, 360), BarLayout.place(384, three, threeLeast, tall, wide, false, handle))
        assertEquals(0, BarLayout.place(384, listOf(63), listOf(48), tall, wide, false, handle).bottom, "clear of it")
    }

    @Test
    fun `above the handle, the bar still keeps clear of the self box, which ATAK lifts by half the handle`() {
        assertEquals(BarPlace(33, 226, 99, 360), BarLayout.place(384, three, threeLeast, tall, wide, true, handle))
        assertEquals(BarPlace(33, 234, 99, 360), BarLayout.place(384, four, fourLeast, tall, wide, true, handle))
        val five = BarLayout.place(384, four + 63, fourLeast + 44, tall, wide, true, handle)
        assertEquals(16 + 58 + 6, five.bottom)
    }

    @Test
    fun `with no bar, or a map not laid out yet, the cards keep their place`() {
        assertEquals(BarPlace(0, 0, 96, 387), BarLayout.place(411, emptyList(), emptyList(), 0, 387, selfBoxInCorner = true))
        assertEquals(BarPlace(0, 0, 96, 400), BarLayout.place(0, three, threeLeast, tall, 0, selfBoxInCorner = true))
    }

    @Test
    fun `a wide card is 400 dp, or the map less 12 dp each side`() {
        assertEquals(400, BarLayout.place(480, three, threeLeast, tall, 400, selfBoxInCorner = true).card)
        assertEquals(387, BarLayout.place(411, three, threeLeast, tall, 387, selfBoxInCorner = true).card)
        assertEquals(0, BarLayout.place(20, three, threeLeast, tall, 0, selfBoxInCorner = true).card)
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
