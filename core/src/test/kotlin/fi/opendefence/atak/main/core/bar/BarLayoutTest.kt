package fi.opendefence.atak.main.core.bar

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BarLayoutTest {
    // At 1 px to the dp, the phone profile upright: 384 dp of map. The Inbox in its tile, at the bottom row's size, and in
    // Finnish, wider; the Markers caption, its letters 9 tall; the Markers group, Enemy and Friendly, as wide as they need
    // and the narrowest each may get with its name at its full size; a family plugin's button, Chat or Echo, with room
    // beside its short name; two of them; two wide ones with room to spare; a later group of one button, no caption. The
    // bottom row's height, the tile's, and how far below the row's top edge its buttons' icons start.
    private val inbox = BarGroup(listOf(45), listOf(44))
    private val inboxRow = BarGroup(listOf(48), listOf(44))
    private val saapuneet = BarGroup(listOf(60), listOf(54))
    private val caption = BarCaption(width = 49, height = 17, inkLeft = 3, inkTop = 4, inkRight = 46, baseline = 13)
    private val markers = BarGroup(listOf(52, 62), listOf(50, 62), caption)
    private val one = BarGroup(listOf(48), listOf(44))
    private val two = BarGroup(listOf(48, 48), listOf(44, 44))
    private val roomy = BarGroup(listOf(70, 70), listOf(56, 56))
    private val later = BarGroup(listOf(48), listOf(44))
    private val wide = 360 // a wide card on the 384 dp map

    private fun parts(
        groups: List<BarGroup>,
        row: Int = 53,
        tile: BarGroup = inbox,
    ) = BarParts(tile, inboxRow, groups, row = row, tile = 48, icons = 4)

    // The Inbox's tile over the caption: the caption's letters, a gap under them and the same gap over them.
    private val over = 3 + 9 + 3

    // An ATAK pane open under the map: its handle at the middle of the map's bottom edge.
    private val handle = Box(left = 152, bottom = 0, right = 232, top = 33)

    // ATAK's location-source line on its side, "Network Signal Derived", in the map's bottom-left corner.
    private val source = Box(left = 0, bottom = 0, right = 194, top = 32)

    // ATAK's zoom buttons at the map's left edge, their touch area, on the phone on its side.
    private val zoom = Box(left = 0, bottom = 106, right = 48, top = 202)

    private fun place(
        width: Int,
        groups: List<BarGroup>,
        selfBoxInCorner: Boolean,
        column: Int = wide,
        handle: Box? = null,
        row: Int = 53,
        source: Box? = null,
        zoom: Box? = null,
    ) = BarLayout.place(width, parts(groups, row), column, selfBoxInCorner, handle, source, zoom)

    @Test
    fun `the bar sits flush on the map's bottom edge, on ATAK's bottom bar, its bottom row as wide as its buttons`() {
        val alone = place(384, listOf(markers), false)
        assertEquals(0, alone.bottom)
        assertEquals(52 + 62 + 4, alone.width)
        assertEquals(listOf(52, 62), alone.widths)
        assertFalse(alone.oneRow)
        assertEquals(52, alone.column, "the Inbox and Enemy under it, as wide as the wider")
        val echo = place(384, listOf(one, markers), false)
        assertEquals(listOf(48, 52, 62), echo.widths)
        assertEquals(48 + 52 + 62 + 4, echo.width)
        assertEquals(BarLayout.TILE_GAP_DP, echo.rise)
    }

    @Test
    fun `a caption's letters are centred over its group, and the Inbox's tile lifts just past them only where it covers them`() {
        // Enemy and Friendly from 2 to 116: the caption's letters centred, which the tile, 56 wide, would cover.
        val alone = place(384, listOf(markers), false)
        assertEquals(listOf(BarLabel(34, 3 - (17 - 13))), alone.captions, "the letters 3 above the row")
        assertTrue(abs(2 * 34 + 3 + 46 - (2 + 116)) <= 1)
        assertEquals(over, alone.rise)
        // The gap over the letters to the tile is the gap under them to the row.
        val letters = alone.captions.single()!!.rise + caption.height
        assertEquals(alone.rise - (letters - caption.inkTop), BarLayout.CAPTION_RISE_DP)
        assertEquals(letters - caption.baseline, BarLayout.CAPTION_RISE_DP)
        // Echo under the tile: Enemy and Friendly from 50 to 164, the caption clear of the tile, which stays put.
        val echo = place(384, listOf(one, markers), false)
        assertEquals(listOf(null, BarLabel((50 + 164 - 3 - 46) / 2, -1)), echo.captions)
        assertEquals(BarLayout.TILE_GAP_DP, echo.rise)
        val captions = place(788, listOf(two, markers, later.copy(caption = caption)), false).captions
        assertEquals(listOf(null, BarLabel((98 + 212 - 49) / 2, -1), BarLabel((212 + 260 - 49) / 2, -1)), captions)
        val longer = caption.copy(width = 70, inkRight = 67)
        assertEquals(0, place(384, listOf(one.copy(caption = longer)), false).captions.single()!!.left, "never past the bar's edge")
    }

    @Test
    fun `the Inbox and the bottom row's first button are as wide as the wider, so they stand on one axis`() {
        val fi = BarLayout.place(384, parts(listOf(markers), tile = saapuneet), wide, false)
        assertEquals(60, fi.column, "Enemy as wide as Saapuneet")
        assertEquals(listOf(60, 62), fi.widths)
        assertEquals(listOf(BarLabel((2 + 124 - 49) / 2, -1)), fi.captions)
        assertEquals(over, fi.rise)
        val echo = BarLayout.place(384, parts(listOf(one, markers), tile = saapuneet), wide, false)
        assertEquals(listOf(60, 52, 62), echo.widths)
        assertEquals(BarLayout.TILE_GAP_DP, echo.rise, "the caption clear of the tile")
    }

    @Test
    fun `beside the self box in the corner the bar stays flush, a gap from it, its buttons narrower only by their room`() {
        val beside = place(384, listOf(two, markers), selfBoxInCorner = true)
        assertEquals(0, beside.bottom)
        assertEquals(48 + 48 + 52 + 62 + 4, beside.width)
        // 12 short of the self box's 234 less the gap: each button 3 narrower, none below its least.
        val squeezed = place(384, listOf(roomy, two), selfBoxInCorner = true)
        assertEquals(0, squeezed.bottom)
        assertEquals(listOf(67, 67, 45, 45), squeezed.widths)
        assertEquals(234 - 6, squeezed.width)
    }

    @Test
    fun `where its buttons would have to shrink a name, the bar sits just above the self box, in one row`() {
        // Friendly has no room to give: one row, the Inbox first, at the bottom row's size, its names at their size.
        val above = place(300, listOf(two, markers), selfBoxInCorner = true)
        assertEquals(58 + 6, above.bottom)
        assertTrue(above.oneRow)
        assertEquals(listOf(48, 48, 48, 52, 62), above.widths)
        // A later group adds one entry.
        val grown = place(384, listOf(two, markers, later), selfBoxInCorner = true)
        assertEquals(64, grown.bottom)
        assertEquals(listOf(null, BarLabel((146 + 260 - 49) / 2, -1), null), grown.captions)
        assertEquals(64 + 53 - 1 + 17 + 8, grown.cards, "the wide card over the caption")
    }

    @Test
    fun `on a narrow map, a bar that cannot get narrow enough beside the server icon fits the room above it`() {
        val place = place(256, listOf(two, markers, later), selfBoxInCorner = false, column = 232)
        assertEquals(20 + 6, place.bottom)
        assertEquals(256, place.width)
    }

    @Test
    fun `a map too narrow even for the narrowest bar gets it at its width, clear of the corner`() {
        val place = place(150, listOf(one, markers), true, 126)
        assertEquals(64, place.bottom)
        assertEquals(150, place.width)
        // 64 short: each button 16 narrower; the caption centred over Enemy and Friendly.
        assertEquals(listOf(32, 32, 36, 46), place.widths)
        assertEquals(listOf(null, BarLabel((66 + 148 - 49) / 2, -1)), place.captions)
        assertEquals(126, place.card)
    }

    @Test
    fun `on its side the bar is the same, flush in the bottom-left corner, the wide card above only what it overlaps`() {
        // The phone profile on its side: 788 dp of map; the wide card's column starts 194 dp from its left edge.
        val echo = place(788, listOf(one, markers), true, 400)
        assertEquals(0, echo.bottom)
        assertFalse(echo.oneRow)
        assertEquals(96, echo.cards)
        assertEquals(400, echo.card)
        assertEquals(96, place(788, listOf(two, markers), true, 400).cards, "the bottom row, under it")
    }

    @Test
    fun `on its side, the bar sits just above ATAK's location-source line, in one row, and flush again without it`() {
        val above = place(788, listOf(one, markers), false, 400, source = source)
        assertEquals(32, above.bottom)
        assertTrue(above.oneRow)
        assertEquals(listOf(48, 48, 52, 62), above.widths, "the Inbox, Echo, Enemy and Friendly")
        assertEquals(32, place(788, listOf(markers), false, 400, source = source).bottom)
        assertEquals(0, place(788, listOf(one, markers), false, 400).bottom, "flush without it")
        val high = Box(left = 0, bottom = 200, right = 194, top = 232)
        assertEquals(0, place(788, listOf(one, markers), false, 400, source = high).bottom, "clear of the bar where it is")
    }

    @Test
    fun `where the Inbox's tile would reach into ATAK's zoom buttons above it, the bar has one row, flush`() {
        // The Inbox over the Markers caption: 53 + 15 + 48 = 116 tall in two rows, past the zoom buttons' 106.
        val one = place(788, listOf(markers), false, 400, zoom = zoom)
        assertTrue(one.oneRow)
        assertEquals(0, one.bottom)
        // Echo under the Inbox: 53 + 4 + 48 = 105 tall, just under them.
        assertFalse(place(788, listOf(this.one, markers), false, 400, zoom = zoom).oneRow)
        assertFalse(place(788, listOf(markers), false, 400, zoom = zoom.copy(left = 60, right = 108)).oneRow, "not over the tile")
    }

    @Test
    fun `on the phone on its side, in px as laid out, two rows with a plugin's button clear ATAK's zoom buttons`() {
        // The phone profile, 2.8125 px to the dp, on its side: the Inbox 124 px wide in its 134 px tile and 135 px in the
        // row; Echo 135; Enemy 148 and Friendly 166, their names at full size; the row 150 tall; "Markers", its letters
        // from 10 to 35 in a 145 × 46 view. ATAK's zoom buttons end 299 px above the map's bottom edge.
        val markers = BarGroup(listOf(148, 166), listOf(148, 166), BarCaption(145, 46, 9, 10, 136, 35))
        val echo = BarGroup(listOf(135), listOf(124))
        val parts = BarParts(BarGroup(listOf(124), listOf(124)), BarGroup(listOf(135), listOf(124)), listOf(echo, markers), 150, 134, 10)
        val zoom = Box(left = 0, bottom = 299, right = 135, top = 569)
        val two = BarLayout.place(2215, parts, 1125, false, zoom = zoom, density = 2.8125f)
        assertFalse(two.oneRow, "150 + 11 + 134 = 295 px, 4 px under the zoom buttons")
        assertEquals(11, two.rise)
        assertTrue(BarLayout.place(2215, parts, 1125, false, zoom = zoom.copy(bottom = 294), density = 2.8125f).oneRow)
        // With no plugin, the tile lifts over the caption's letters, 8 + 25 + 8 px, and would reach 325 px up.
        val alone = BarLayout.place(2215, parts.copy(groups = listOf(markers)), 1125, false, zoom = zoom, density = 2.8125f)
        assertTrue(alone.oneRow)
        assertEquals(listOf(135, 148, 166), alone.widths)
    }

    @Test
    fun `on the phone, in px as laid out, the Inbox clears the caption's letters by the gap under them`() {
        // The phone profile, 2.8125 px to the dp: the Inbox 124 px wide in its 134 px tile; Enemy 148 and Friendly 166,
        // the row 150 tall; "Markers", its letters from 10 to 35 in a 145 × 46 view.
        val markers = BarGroup(listOf(148, 166), listOf(148, 166), BarCaption(145, 46, 9, 10, 136, 35))
        val parts = BarParts(BarGroup(listOf(124), listOf(124)), BarGroup(listOf(135), listOf(124)), listOf(markers), 150, 134, 10)
        val place = BarLayout.place(2215, parts, 1125, false, density = 2.8125f)
        assertEquals(8 + 25 + 8, place.rise, "3 dp under the letters, and over them")
        assertEquals(listOf(BarLabel((5 + 319 - 9 - 136) / 2, 8 - (46 - 35))), place.captions)
    }

    @Test
    fun `the cards lift above a row or a caption of the bar only where they would overlap it`() {
        assertEquals(53 + over + 48 + 8, place(384, listOf(markers), false).cards, "a wide card over the Inbox's tile")
        assertEquals(96, place(384, listOf(markers), false, column = 200).cards, "a chip over the bottom row")
        assertEquals(96, place(384, listOf(markers), false, column = 100).cards, "a chip clear of the bar")
        // A large font: the bottom row is 92 tall, on the phone on its side; Markers reaches past 194.
        val big = 92
        assertEquals(big - 1 + 17 + 8, place(788, listOf(roomy, markers), false, 400, row = big).cards, "over the caption")
        assertEquals(big + 8, place(788, listOf(roomy, markers.copy(caption = null)), false, 400, row = big).cards)
        assertEquals(96, place(788, listOf(one, markers), false, 200, row = big).cards, "a chip clear of the bar")
    }

    @Test
    fun `with an ATAK pane open under the map, the bar has one row, just above the handle where it would reach it`() {
        val above = place(384, listOf(one, markers), false, handle = handle)
        assertTrue(above.oneRow)
        assertEquals(33, above.bottom)
        assertEquals(listOf(48, 48, 52, 62), above.widths, "no name smaller")
        assertEquals(listOf(null, BarLabel((98 + 212 - 49) / 2, -1)), above.captions)
        assertEquals(33 + 53 - 1 + 17 + 8, above.cards)
        val alone = place(384, listOf(markers), false, handle = handle)
        assertTrue(alone.oneRow)
        assertEquals(33, alone.bottom, "162 wide: past the handle less the gap")
        val beside = place(384, listOf(markers), false, handle = handle.copy(left = 300, right = 380))
        assertTrue(beside.oneRow)
        assertEquals(0, beside.bottom, "a gap from the handle")
        assertNotNull(beside.brackets.single(), "the bracket in one row too")
    }

    @Test
    fun `above the handle, the bar still keeps clear of the self box, which ATAK lifts by half the handle`() {
        assertEquals(33, place(384, listOf(one, markers), true, handle = handle).bottom)
        assertEquals(16 + 58 + 6, place(384, listOf(two, markers), true, handle = handle).bottom)
        assertEquals(16 + 58 + 6, place(384, listOf(two, markers, later), true, handle = handle).bottom)
    }

    @Test
    fun `a caption's bracket runs from beside its letters to over its group's first and last buttons, alike far out`() {
        // Markers, its letters from 37 to 80, their middle 8 above the row, over Enemy, 2 to 53, and Friendly, 54 to 115.
        val expected =
            BarBracket(
                BarArm(BarPoint(35, -8), BarPoint(31, -8), BarPoint(31, 4)),
                BarArm(BarPoint(81, -8), BarPoint(85, -8), BarPoint(85, 4)),
            )
        assertEquals(expected, BarLayout.bracket(37..80, -8, 2..53, 54..115, 4, gap = 2, run = 4))
        assertEquals(listOf(expected), place(384, listOf(markers), false).brackets, "as the bar places it")
        // In px on the phone: Enemy 146 and Friendly 167 wide, their centres 82 and 75 from the caption's: each line
        // ends 79 from it, the least that reaches 11 past its start.
        val english = assertNotNull(BarLayout.bracket(96..223, -20, 5..150, 151..317, 10, gap = 5, run = 11))
        assertEquals(159 - 79, english.left.end.x)
        assertEquals(159 + 79, english.right.end.x)
        assertEquals(159 - english.left.start.x, english.right.start.x - 159)
    }

    @Test
    fun `in Finnish the bracket is alike on both sides over a wide Vihollinen and a narrow Omat`() {
        // Merkit, its letters from 131 to 231, over Vihollinen, 5 to 221, and Omat, 222 to 356.
        val fi = assertNotNull(BarLayout.bracket(131..231, -20, 5..221, 222..356, 10, gap = 5, run = 11))
        val centre = 181
        assertEquals(centre - fi.left.end.x, fi.right.end.x - centre, "both lines end alike far out")
        assertEquals(centre - fi.left.start.x, fi.right.start.x - centre)
        assertEquals(74, fi.right.end.x - centre, "within Omat's middle half")
        assertTrue(fi.left.end.x in 5 + 54..221 - 54, "within Vihollinen's middle half")
    }

    @Test
    fun `no bracket where the caption is too wide for its buttons, as over one narrow button`() {
        assertNull(BarLayout.bracket(0..120, -8, 2..53, 54..115, 4, gap = 2, run = 4))
        assertNull(BarLayout.bracket(20..36, -8, 2..53, 2..53, 4, gap = 2, run = 4))
        assertNull(BarLayout.bracket(37..106, -8, 2..53, 54..115, 4, gap = 2, run = 4), "a line past the middle half of Friendly")
        assertEquals(listOf(null), place(384, listOf(one.copy(caption = caption)), false).brackets)
    }

    @Test
    fun `with no bar, or a map not laid out yet, the cards keep their place`() {
        assertEquals(BarPlace(0, 0, 96, 387), BarLayout.place(411, null, 387, true))
        assertEquals(BarPlace(0, 0, 96, 387), place(411, listOf(BarGroup(emptyList(), emptyList(), caption)), true, 387))
        assertEquals(BarPlace(0, 0, 96, 400), place(0, listOf(markers), true, 0))
        assertEquals(BarPlace(0, 0, 270, 1125), BarLayout.place(0, null, 0, true, density = 2.8125f))
    }

    @Test
    fun `a wide card is 400 dp, or the map less 12 dp each side`() {
        assertEquals(400, BarLayout.card(480))
        assertEquals(387, BarLayout.card(411))
        assertEquals(0, BarLayout.card(20))
        assertEquals(1080 - 67, BarLayout.card(1080, 2.8125f))
        assertEquals(387, place(411, listOf(markers), true, 387).card)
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
