package fi.opendefence.atak.main.core.bar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BarLayoutTest {
    // The phone profile upright, 384 dp of map, font 1.15: the Inbox, in its tile 71 dp wide; the Markers group,
    // Observations and Friendly, as wide as they need, the narrowest each may get, and its caption's width; a family
    // plugin's button, Chat or Echo; a later group of one button with no caption. The bottom row's height, the tile's
    // above it, and a caption's.
    private val inbox = BarGroup(listOf(63), listOf(44))
    private val markers = BarGroup(listOf(92, 63), listOf(72, 48), caption = 66)
    private val one = BarGroup(listOf(63), listOf(44))
    private val two = BarGroup(listOf(63, 63), listOf(44, 44))
    private val row = 58
    private val top = 54
    private val caption = 22
    private val wide = 360 // a wide card on the 384 dp map

    // An ATAK pane open under the map: its handle at the middle of the map's bottom edge.
    private val handle = Box(left = 152, bottom = 0, right = 232, top = 33)

    private fun place(
        widthDp: Int,
        groups: List<BarGroup>,
        selfBoxInCorner: Boolean,
        columnDp: Int = wide,
        handle: Box? = null,
        rowDp: Int = row,
    ) = BarLayout.place(widthDp, inbox, groups, rowDp, caption, columnDp, selfBoxInCorner, handle)

    @Test
    fun `the bar sits flush on the map's bottom edge, on ATAK's bottom bar, its bottom row as wide as its buttons`() {
        assertEquals(BarPlace(0, 163, 120, 360, listOf(75)), place(384, listOf(markers), false))
        assertEquals(BarPlace(0, 226, 120, 360, listOf(null, 75)), place(384, listOf(one, markers), false))
        assertEquals(BarPlace(0, 289, 120, 360, listOf(null, 130)), place(384, listOf(two, markers), false))
    }

    @Test
    fun `a caption starts at its group's first button, or right of the Inbox's tile above the first button`() {
        assertEquals(listOf(75), place(384, listOf(markers), false).captions, "the tile above Observations")
        assertEquals(listOf(null, 4 + 63 + 63), place(384, listOf(two, markers), false).captions)
        assertEquals(listOf(null, 130, 130 + 92 + 63), place(788, listOf(two, markers, one.copy(caption = 50)), false).captions)
    }

    @Test
    fun `beside the self box in the corner, the bar stays flush, its buttons narrower where they would reach it`() {
        assertEquals(BarPlace(0, 226, 120, 360, listOf(null, 75)), place(384, listOf(one, markers), selfBoxInCorner = true))
        // 55 dp short: each button 14 dp narrower, so the Markers group starts 27 dp further left.
        assertEquals(BarPlace(0, 384 - 150, 120, 360, listOf(null, 130 - 27)), place(384, listOf(two, markers), selfBoxInCorner = true))
    }

    @Test
    fun `a later group adds one entry, and a bar that cannot get narrow enough sits just above the self box, in one row`() {
        // Five buttons: Friendly would get 39 dp. Then six in one row, the Inbox first, each 6 dp narrower.
        val place = place(384, listOf(two, markers, one), selfBoxInCorner = true)
        assertEquals(BarPlace(58 + 6, 384, 58 + 6 + row + 4 + caption + 8, 360, listOf(null, 193 - 15, null), oneRow = true), place)
    }

    @Test
    fun `on a narrow map, a bar that cannot get narrow enough beside the server icon fits the room above it`() {
        val place = place(288, listOf(two, markers, one), selfBoxInCorner = false, columnDp = 264)
        assertEquals(20 + 6, place.bottom)
        assertEquals(288, place.width)
    }

    @Test
    fun `a map too narrow even for the narrowest bar gets it at its width, clear of the corner`() {
        val place = place(150, listOf(one, markers), true, 126)
        assertEquals(BarPlace(64, 150, 64 + row + 4 + caption + 8, 126, listOf(null, 130 - 69), oneRow = true), place)
    }

    @Test
    fun `a button gets no narrower than its name at three quarters of its size, nor 44 dp`() {
        assertEquals(36 + 12, BarLayout.least(59), "Friendly: a 47 dp name")
        assertEquals(60 + 12, BarLayout.least(92), "Observations: an 80 dp name")
        assertEquals(44, BarLayout.least(45), "Inbox")
    }

    @Test
    fun `on its side the bar is the same, flush in the bottom-left corner, the wide card above only what it overlaps`() {
        // The phone profile on its side: 788 dp of map; the wide card's column starts 194 dp from its left edge.
        assertEquals(BarPlace(0, 226, 96, 400, listOf(null, 75)), place(788, listOf(one, markers), true, 400))
        assertEquals(BarPlace(0, 289, 96, 400, listOf(null, 130)), place(788, listOf(two, markers), true, 400), "the caption, under it")
    }

    @Test
    fun `the cards lift above a row or a caption of the bar only where they would overlap it`() {
        assertEquals(row + top + 8, place(384, listOf(markers), false).cards, "a wide card over the Inbox's tile")
        assertEquals(96, place(384, listOf(markers), false, columnDp = 200).cards, "a chip over the bottom row and the caption")
        assertEquals(96, place(384, listOf(markers), false, columnDp = 100).cards, "a chip clear of the bar")
        // A large font: the bottom row is 92 dp tall, on the phone on its side.
        val big = 92
        assertEquals(big + 8, place(788, listOf(one, markers), false, 400, rowDp = big).cards)
        assertEquals(big + 4 + caption + 8, place(788, listOf(two, markers), false, 400, rowDp = big).cards, "and the caption")
        assertEquals(96, place(788, listOf(one, markers), false, 200, rowDp = big).cards, "a chip clear of the bar")
    }

    @Test
    fun `with an ATAK pane open under the map, a bar that would cover its handle sits just above it, in one row`() {
        val above = place(384, listOf(one, markers), false, handle = handle)
        assertEquals(BarPlace(33, 289, 33 + row + 4 + caption + 8, 360, listOf(null, 130), oneRow = true), above)
        assertEquals(BarPlace(0, 152, 120, 360, listOf(75)), place(384, listOf(markers), false, handle = handle), "narrower beside it")
    }

    @Test
    fun `above the handle, the bar still keeps clear of the self box, which ATAK lifts by half the handle`() {
        assertEquals(BarPlace(33, 234, 125, 360, listOf(null, 103), oneRow = true), place(384, listOf(one, markers), true, handle = handle))
        assertEquals(BarPlace(80, 352, 172, 360, listOf(null, 193), oneRow = true), place(384, listOf(two, markers), true, handle = handle))
        assertEquals(16 + 58 + 6, place(384, listOf(two, markers, one), true, handle = handle).bottom)
    }

    @Test
    fun `with no bar, or a map not laid out yet, the cards keep their place`() {
        assertEquals(BarPlace(0, 0, 96, 387), place(411, emptyList(), true, 387))
        assertEquals(BarPlace(0, 0, 96, 387), place(411, listOf(BarGroup(emptyList(), emptyList(), 64)), true, 387))
        assertEquals(BarPlace(0, 0, 96, 400), place(0, listOf(markers), true, 0))
    }

    @Test
    fun `a wide card is 400 dp, or the map less 12 dp each side`() {
        assertEquals(400, place(480, listOf(markers), true, 400).card)
        assertEquals(387, place(411, listOf(markers), true, 387).card)
        assertEquals(0, place(20, listOf(markers), true, 0).card)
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
