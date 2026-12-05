package fi.opendefence.atak.main.core.bar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BarLayoutTest {
    // At 1 px to the dp, the phone profile upright: 384 dp of map. The Inbox in its tile, at the bottom row's size, and in
    // Finnish, wider; Markers as wide as it needs, with no room to give at its name's full size, and in Finnish, Merkit,
    // its icon wider than its name; a family plugin's button, Chat or Echo, with room beside its short name; two of them;
    // two wide ones with room to spare. The bottom row's height and the tile's.
    private val inbox = BarGroup(listOf(45), listOf(44))
    private val inboxRow = BarGroup(listOf(48), listOf(44))
    private val saapuneet = BarGroup(listOf(60), listOf(54))
    private val markers = BarGroup(listOf(58), listOf(58))
    private val merkit = BarGroup(listOf(48), listOf(44))
    private val one = BarGroup(listOf(48), listOf(44))
    private val two = BarGroup(listOf(48, 48), listOf(44, 44))
    private val roomy = BarGroup(listOf(90, 90), listOf(70, 70))
    private val wide = 360 // a wide card on the 384 dp map

    private fun parts(
        groups: List<BarGroup>,
        row: Int = 53,
        tile: BarGroup = inbox,
    ) = BarParts(tile, inboxRow, groups, row = row, tile = 48)

    // The Inbox's tile over the bottom row: the row, the gap and the tile.
    private val twoRows = 53 + BarLayout.TILE_GAP_DP + 48

    // An ATAK pane open under the map: its handle at the middle of the map's bottom edge.
    private val handle = Box(left = 152, bottom = 0, right = 232, top = 33)

    // ATAK's location-source line on its side, "Network Signal Derived", in the map's bottom-left corner.
    private val source = Box(left = 0, bottom = 0, right = 194, top = 32)

    // ATAK's zoom buttons at the map's left edge, their touch area, on the phone on its side.
    private val zoom = Box(left = 0, bottom = 106, right = 48, top = 202)

    // ATAK's zoom buttons upright on a short map, their touch area: they reach 50 px up, under the rows' 105.
    private val beside = Box(left = 0, bottom = 50, right = 48, top = 154)

    private fun place(
        width: Int,
        groups: List<BarGroup>,
        selfBoxInCorner: Boolean,
        column: Int = wide,
        handle: Box? = null,
        row: Int = 53,
        source: Box? = null,
        zoom: Box? = null,
        beside: Box? = null,
    ) = BarLayout.place(width, parts(groups, row), column, selfBoxInCorner, handle, source, zoom, beside = beside)

    @Test
    fun `the bar sits flush on the map's bottom edge, on ATAK's bottom bar, its bottom row as wide as its buttons`() {
        val alone = place(384, listOf(markers), false)
        assertEquals(0, alone.bottom)
        assertEquals(58 + 4, alone.width)
        assertEquals(listOf(58), alone.widths)
        assertFalse(alone.oneRow)
        assertEquals(58, alone.column, "the Inbox and Markers under it, as wide as the wider")
        assertEquals(BarLayout.TILE_GAP_DP, alone.rise, "the tile just above the row")
        val echo = place(384, listOf(one, markers), false)
        assertEquals(listOf(48, 58), echo.widths)
        assertEquals(48 + 58 + 4, echo.width)
        assertEquals(BarLayout.TILE_GAP_DP, echo.rise)
    }

    @Test
    fun `the Inbox and the bottom row's first button are as wide as the wider, so they stand on one axis`() {
        val fi = BarLayout.place(384, parts(listOf(merkit), tile = saapuneet), wide, false)
        assertEquals(60, fi.column, "Merkit as wide as Saapuneet")
        assertEquals(listOf(60), fi.widths)
        val echo = BarLayout.place(384, parts(listOf(one, merkit), tile = saapuneet), wide, false)
        assertEquals(listOf(60, 48), echo.widths)
        assertEquals(60, echo.column)
    }

    @Test
    fun `beside the self box in the corner the bar stays flush, a gap from it, its buttons narrower only by their room`() {
        val beside = place(384, listOf(two, markers), selfBoxInCorner = true)
        assertEquals(0, beside.bottom)
        assertEquals(48 + 48 + 58 + 4, beside.width)
        // 4 short of the self box's 234 less the gap: the buttons 1 or 2 narrower, none below its least.
        val squeezed = place(384, listOf(roomy, merkit), selfBoxInCorner = true)
        assertEquals(0, squeezed.bottom)
        assertEquals(listOf(88, 89, 47), squeezed.widths)
        assertEquals(234 - 6, squeezed.width)
    }

    @Test
    fun `where its buttons would have to shrink a name, the bar sits just above the self box, in one row`() {
        // Markers has no room to give: one row, the Inbox first, at the bottom row's size, its names at their size.
        val above = place(300, listOf(two, markers), selfBoxInCorner = true)
        assertEquals(58 + 6, above.bottom)
        assertTrue(above.oneRow)
        assertEquals(listOf(48, 48, 48, 58), above.widths)
        assertEquals(0, above.column)
        assertEquals(0, above.rise)
        assertEquals(64 + 53 + 8, above.cards, "the wide card over the row")
    }

    @Test
    fun `on a narrow map, a bar that cannot get narrow enough beside the server icon fits the room above it`() {
        val place = place(256, listOf(roomy, markers), selfBoxInCorner = false, column = 232)
        assertEquals(20 + 6, place.bottom)
        assertEquals(256, place.width)
    }

    @Test
    fun `a map too narrow even for the narrowest bar gets it at its width, clear of the corner`() {
        val place = place(150, listOf(one, markers), true, 126)
        assertEquals(64, place.bottom)
        assertEquals(150, place.width)
        // 8 short: each button 2 narrower, the first two by a pixel more.
        assertEquals(listOf(45, 45, 56), place.widths)
    }

    @Test
    fun `on its side the bar is the same, flush in the bottom-left corner, the wide card above only what it overlaps`() {
        // The phone profile on its side: 788 dp of map; the wide card's column starts 194 dp from its left edge.
        val echo = place(788, listOf(one, markers), true, 400)
        assertEquals(0, echo.bottom)
        assertFalse(echo.oneRow)
        assertEquals(96, echo.cards)
        assertEquals(96, place(788, listOf(roomy, markers), true, 400).cards, "the bottom row, under it")
    }

    @Test
    fun `on its side, the bar sits just above ATAK's location-source line, in one row, and flush again without it`() {
        val above = place(788, listOf(one, markers), false, 400, source = source)
        assertEquals(32, above.bottom)
        assertTrue(above.oneRow)
        assertEquals(listOf(48, 48, 58), above.widths, "the Inbox, Echo and Markers")
        assertEquals(32, place(788, listOf(markers), false, 400, source = source).bottom)
        assertEquals(0, place(788, listOf(one, markers), false, 400).bottom, "flush without it")
        val high = Box(left = 0, bottom = 200, right = 194, top = 232)
        assertEquals(0, place(788, listOf(one, markers), false, 400, source = high).bottom, "clear of the bar where it is")
    }

    @Test
    fun `where the Inbox's tile would reach into ATAK's zoom buttons above it, the bar has one row, flush`() {
        assertEquals(105, twoRows)
        assertFalse(place(788, listOf(one, markers), false, 400, zoom = zoom).oneRow, "105 tall, just under the zoom buttons")
        // A larger font: 56 + 4 + 48 = 108 tall in two rows, past the zoom buttons' 106.
        val tall = place(788, listOf(markers), false, 400, zoom = zoom, row = 56)
        assertTrue(tall.oneRow)
        assertEquals(0, tall.bottom)
        val beside = zoom.copy(left = 70, right = 118)
        assertFalse(place(788, listOf(markers), false, 400, zoom = beside, row = 56).oneRow, "not over the tile, 62 wide")
    }

    @Test
    fun `on the phone on its side, in px as laid out, two rows clear ATAK's zoom buttons`() {
        // The phone profile, 2.8125 px to the dp, on its side: the Inbox 124 px wide in its 134 px tile and 135 px in the
        // row; Echo 135; Markers 159, its name at full size; the row 150 tall. ATAK's zoom buttons end 299 px above the
        // map's bottom edge.
        val markers = BarGroup(listOf(159), listOf(159))
        val echo = BarGroup(listOf(135), listOf(124))
        val parts = BarParts(BarGroup(listOf(124), listOf(124)), BarGroup(listOf(135), listOf(124)), listOf(echo, markers), 150, 134)
        val zoom = Box(left = 0, bottom = 299, right = 135, top = 569)
        val two = BarLayout.place(2215, parts, 1125, false, zoom = zoom, density = 2.8125f)
        assertFalse(two.oneRow, "150 + 11 + 134 = 295 px, 4 px under the zoom buttons")
        assertEquals(11, two.rise)
        assertEquals(listOf(135, 159), two.widths)
        assertTrue(BarLayout.place(2215, parts, 1125, false, zoom = zoom.copy(bottom = 294), density = 2.8125f).oneRow)
        // With no plugin, the same height: Markers under the Inbox, as wide as the wider.
        val alone = BarLayout.place(2215, parts.copy(groups = listOf(markers)), 1125, false, zoom = zoom, density = 2.8125f)
        assertFalse(alone.oneRow)
        assertEquals(159, alone.column)
        assertEquals(listOf(159), alone.widths)
    }

    @Test
    fun `on the phone upright, in px as laid out, the Inbox over Echo, then Markers, flush beside the self box`() {
        // The phone profile, 2.8125 px to the dp, upright: 1080 px of map, the wide card 1013 px; as above.
        val markers = BarGroup(listOf(159), listOf(159))
        val echo = BarGroup(listOf(135), listOf(124))
        val parts = BarParts(BarGroup(listOf(124), listOf(124)), BarGroup(listOf(135), listOf(124)), listOf(echo, markers), 150, 134)
        val place = BarLayout.place(1080, parts, BarLayout.card(1080, 2.8125f), true, density = 2.8125f)
        assertEquals(0, place.bottom)
        assertFalse(place.oneRow)
        assertEquals(listOf(135, 159), place.widths)
        assertEquals(135 + 159 + 2 * 5, place.width)
        assertEquals(135, place.column)
        assertEquals(150 + 11 + 134 + 22, place.cards, "the wide card over the Inbox's tile")
    }

    @Test
    fun `upright, where the rows reach ATAK's zoom buttons, the bar keeps its shape and starts beside them`() {
        val moved = place(384, listOf(one, markers), false, beside = beside)
        assertEquals(48 + 6, moved.left)
        assertFalse(moved.oneRow)
        assertEquals(0, moved.bottom)
        assertEquals(listOf(48, 58), moved.widths)
        assertEquals(0, place(384, listOf(one, markers), false).left, "flush at the map's edge without them")
    }

    @Test
    fun `where the zoom buttons end at the rows' height, or begin past the first column, the bar stays at the edge`() {
        val none = place(384, listOf(one, markers), false)
        assertEquals(none, place(384, listOf(one, markers), false, beside = beside.copy(bottom = twoRows)))
        assertEquals(none, place(384, listOf(one, markers), false, beside = beside.copy(bottom = twoRows + 40)))
        // The first column is 48 wide with its two insets: buttons that start at 52 or later are not under it.
        assertEquals(none, place(384, listOf(one, markers), false, beside = beside.copy(left = 52, right = 100)))
        assertEquals(100 + 6, place(384, listOf(one, markers), false, beside = beside.copy(left = 51, right = 100)).left)
    }

    @Test
    fun `beside the zoom buttons, a bar too wide for the room left narrows its buttons by it, or goes to one row`() {
        // 308 dp: the corner's 20 dp and the gap take 26, the zoom buttons' 54: 228 left for the bar, 224 for its buttons.
        val narrowed = place(308, listOf(roomy, merkit), false, column = 200, beside = beside)
        assertEquals(54, narrowed.left)
        assertFalse(narrowed.oneRow)
        assertEquals(0, narrowed.bottom)
        assertEquals(listOf(88, 89, 47), narrowed.widths)
        assertEquals(308 - 26 - 54, narrowed.width, "the room, and no more")
        // Markers has no name to shrink: 140 left of the 146 the buttons need at least.
        val tight = place(224, listOf(two, markers), false, column = 100, beside = beside)
        assertEquals(54, tight.left)
        assertTrue(tight.oneRow)
        assertFalse(place(224, listOf(two, markers), false, column = 100).oneRow)
    }

    @Test
    fun `the cards lift when the bar's start beside the zoom buttons puts it under their column`() {
        // The column ends 92 from the map's edge: the bar's 62 does not reach it, 54 + 62 does.
        assertEquals(96, place(384, listOf(markers), false, column = 200).cards)
        val lifted = place(384, listOf(markers), false, column = 200, beside = beside)
        assertEquals(54, lifted.left)
        assertEquals(twoRows + 8, lifted.cards, "over the Inbox's tile")
        // The column's edge is 112 from the map's: the tile, at 54 + 52, stays clear, so only the bottom row lifts the cards.
        val low = place(384, listOf(one, markers), false, column = 160, row = 100, beside = beside)
        assertEquals(108, low.cards, "over the bottom row")
        assertEquals(96, place(384, listOf(one, markers), false, column = 160, row = 100).cards)
    }

    @Test
    fun `on the phone upright and short, in px as measured, the bar starts past ATAK's zoom buttons`() {
        // The phone profile, 2.8125 px to the dp, upright: a map 723 px tall, the zoom buttons 26 to 105 px from its left
        // edge and 77 to 276 px above its bottom edge. The rows are 295 px tall.
        val markers = BarGroup(listOf(159), listOf(159))
        val echo = BarGroup(listOf(135), listOf(124))
        val parts = BarParts(BarGroup(listOf(124), listOf(124)), BarGroup(listOf(135), listOf(124)), listOf(echo, markers), 150, 134)
        val zoom = Box(26, 77, 105, 276)
        val place = BarLayout.place(1080, parts, BarLayout.card(1080, 2.8125f), true, density = 2.8125f, beside = zoom)
        assertEquals(105 + 16, place.left, "the gap is 6 dp, 16 px")
        assertTrue(place.left >= zoom.right, "no button under them")
        assertFalse(place.oneRow)
        assertEquals(0, place.bottom)
        assertEquals(listOf(135, 159), place.widths)
        assertEquals(150 + 11 + 134 + 22, place.cards)
    }

    @Test
    fun `the cards lift above a row of the bar only where they would overlap it`() {
        assertEquals(twoRows + 8, place(384, listOf(markers), false).cards, "a wide card over the Inbox's tile")
        assertEquals(96, place(384, listOf(one, markers), false, column = 200).cards, "a chip over the bottom row")
        assertEquals(96, place(384, listOf(markers), false, column = 100).cards, "a chip clear of the bar")
        // A large font: the bottom row is 92 tall, on the phone on its side; two wide plugins' buttons and Markers reach
        // past 194.
        val big = 92
        assertEquals(big + 8, place(788, listOf(roomy, markers), false, 400, row = big).cards, "over the bottom row")
        assertEquals(96, place(788, listOf(one, markers), false, 200, row = big).cards, "a chip clear of the bar")
    }

    @Test
    fun `with an ATAK pane open under the map, the bar has one row, just above the handle where it would reach it`() {
        val above = place(384, listOf(one, markers), false, handle = handle)
        assertTrue(above.oneRow)
        assertEquals(33, above.bottom, "154 wide: past the handle less the gap")
        assertEquals(listOf(48, 48, 58), above.widths, "no name smaller")
        assertEquals(96, above.cards)
        val alone = place(384, listOf(markers), false, handle = handle)
        assertTrue(alone.oneRow)
        assertEquals(0, alone.bottom, "106 wide: a gap from the handle")
        assertEquals(listOf(48, 58), alone.widths)
    }

    @Test
    fun `above the handle, the bar still keeps clear of the self box, which ATAK lifts by half the handle`() {
        assertEquals(33, place(384, listOf(one, markers), true, handle = handle).bottom)
        assertEquals(16 + 58 + 6, place(384, listOf(roomy, markers), true, handle = handle).bottom)
    }

    // Whether two boxes share any area: boxes that only touch do not.
    private fun overlap(
        a: Box,
        b: Box,
    ) = a.left < b.right && b.left < a.right && a.bottom < b.top && b.bottom < a.top

    @Test
    fun `above the handle, the bar starts beside the zoom buttons where its one row, at the height it ends at, reaches them`() {
        // Two rows would sit under the zoom buttons' 110, so their start was left at 0: but the handle forces one row, and
        // the self box lifts it to 80, where it does reach them.
        val zoomBox = Box(0, 110, 48, 210)
        val place = place(384, listOf(two, one, markers), true, handle = handle, beside = zoomBox)
        assertTrue(place.oneRow)
        assertEquals(16 + 58 + 6, place.bottom, "above the self box, which ATAK lifts by half the handle")
        assertEquals(48 + 6, place.left, "right of the zoom buttons, a gap from them")
        assertEquals(listOf(48, 48, 48, 48, 58), place.widths, "the Inbox first, no name smaller")
        val row = Box(place.left, place.bottom, place.left + place.width, place.bottom + 53)
        assertFalse(overlap(row, zoomBox), "the row starts where the zoom buttons end")
        assertFalse(overlap(row, handle), "the row is above the handle")
        assertTrue(place.bottom >= handle.top, "the row is at or above the handle's top")
    }

    @Test
    fun `a start the row no longer needs at the height it ends at is dropped`() {
        // The zoom buttons end at 30, over the row at the map's bottom edge, but under the row lifted to the handle's 33.
        val low = Box(0, 10, 48, 30)
        val place = place(384, listOf(one, markers), false, handle = handle, beside = low)
        assertTrue(place.oneRow)
        assertEquals(33, place.bottom, "just above the handle")
        assertEquals(0, place.left, "flush at the map's edge: the row clears the zoom buttons")
    }

    @Test
    fun `on the phone upright with a pane's handle, in px as measured, the one row starts past the zoom buttons it would reach`() {
        // The phone profile, 2.8125 px to the dp, upright: 1080 px of map, ATAK's handle 427 to 652 px from its left edge,
        // 93 px tall. The Inbox, then Chat, Drones and Markers, the family plugins' buttons as wide as Echo above; the row
        // is 150 tall. The zoom buttons as measured on the short map above.
        val markers = BarGroup(listOf(159), listOf(159))
        val family = BarGroup(listOf(135), listOf(124))
        val parts =
            BarParts(BarGroup(listOf(124), listOf(124)), BarGroup(listOf(135), listOf(124)), listOf(family, family, markers), 150, 134)
        val handle = Box(left = 427, bottom = 0, right = 652, top = 93)
        val zoom = Box(26, 77, 105, 276)

        fun place(
            selfBoxInCorner: Boolean,
            beside: Box,
        ): BarPlace {
            val across = BarLayout.card(1080, 2.8125f)
            return BarLayout.place(1080, parts, across, selfBoxInCorner, handle = handle, density = 2.8125f, beside = beside)
        }

        // The self box is off the map, in ATAK's `bottom_bar`: the row sits just above the handle.
        val bar = place(false, zoom)
        assertTrue(bar.oneRow)
        assertEquals(listOf(135, 135, 135, 159), bar.widths)
        assertEquals(93, bar.bottom, "just above the handle")
        assertEquals(105 + 16, bar.left, "the zoom buttons reach 77 to 276 px, over the row's 93 to 243: it starts past them, 6 dp")
        assertFalse(overlap(Box(bar.left, bar.bottom, bar.left + bar.width, bar.bottom + 150), zoom))
        // Where the zoom buttons begin above the row's 243 px, though under the 295 px two rows would reach, the one row
        // stays flush at the map's edge: a start decided for two rows would have pushed it past them.
        val clear = place(false, zoom.copy(bottom = 260, top = 459))
        assertEquals(93, clear.bottom)
        assertEquals(0, clear.left, "the zoom buttons are over the row")

        // The self box in the corner, 150 dp wide and 58 tall, lifted by half the handle's height: the row clears it too.
        val self = Box(1080 - 421, 46, 1080, 46 + 163)
        val corner = place(true, zoom)
        val row = Box(corner.left, corner.bottom, corner.left + corner.width, corner.bottom + 150)
        assertTrue(corner.oneRow)
        assertEquals(46 + 163 + 16, corner.bottom, "just above the self box, a gap of 6 dp: 512 px of room beside it is not enough")
        assertEquals(105 + 16, corner.left, "past the zoom buttons, which still reach the row's 225 to 375 px")
        assertEquals(listOf(135, 135, 135, 159), corner.widths)
        assertFalse(overlap(row, handle), "clear of the handle")
        assertFalse(overlap(row, self), "clear of the self box")
        assertFalse(overlap(row, zoom), "clear of the zoom buttons")
    }

    @Test
    fun `with no bar, or a map not laid out yet, the cards keep their place`() {
        assertEquals(BarPlace(0, 0, 96), BarLayout.place(411, null, 387, true))
        assertEquals(BarPlace(0, 0, 96), place(411, listOf(BarGroup(emptyList(), emptyList())), true, 387))
        assertEquals(BarPlace(0, 0, 96), place(0, listOf(markers), true, 0))
        assertEquals(BarPlace(0, 0, 270), BarLayout.place(0, null, 0, true, density = 2.8125f))
    }

    @Test
    fun `a wide card is 400 dp, or the map less 12 dp each side`() {
        assertEquals(400, BarLayout.card(480))
        assertEquals(387, BarLayout.card(411))
        assertEquals(0, BarLayout.card(20))
        assertEquals(1080 - 67, BarLayout.card(1080, 2.8125f))
    }

    // The map with a family plugin's pane open upright: 384 × 257 dp, the toolbar 72 and the cards' usual place 96 above
    // the bottom edge, so a column up to 89 dp tall fits. ATAK's left column: its compass, lock and zoom buttons.
    private val left = Box(left = 0, bottom = 100, right = 48, top = 240)

    @Test
    fun `a column that fits between the toolbar and the cards stays centred, where the cards are`() {
        val fits = BarLayout.column(384, 257, 89, 96, left)
        assertEquals(ColumnPlace(96, 12, 360, false), fits)
        assertEquals(ColumnPlace(130, 12, 360, false), BarLayout.column(384, 257, 40, 130, left), "lifted over the bar")
        assertFalse(BarLayout.column(384, 0, 500, 96, left).short, "a map not laid out yet")
    }

    @Test
    fun `a column too tall stands as low as it must, beside ATAK's left column, as wide as the map leaves it`() {
        val short = BarLayout.column(384, 257, 150, 96, left)
        assertEquals(ColumnPlace(35, 56, 316, true), short, "under the toolbar, 8 dp right of the buttons, 12 dp from the edge")
        assertEquals(56, short.left)
        assertEquals(257 - 72 - 150, short.bottom)
        assertEquals(35, BarLayout.column(384, 257, 150, 300, left).bottom, "wherever the cards would be, the bar does not lift it")
        assertEquals(
            ColumnPlace(0, 56, 316, true),
            BarLayout.column(384, 257, 400, 96, left),
            "taller than the map: flush, under the toolbar",
        )
        assertEquals(400, BarLayout.column(800, 257, 150, 96, left).width, "at most a wide card")
    }

    @Test
    fun `where ATAK shows no left column a too tall column stays centred`() {
        assertEquals(ColumnPlace(35, 12, 360, true), BarLayout.column(384, 257, 150, 96, null))
    }

    @Test
    fun `the column's place follows the density, and where it stands does not depend on how tall it is`() {
        val side = Box(0, 300, 144, 700)
        val dense = BarLayout.column(1080, 720, 400, 288, side, 3f)
        assertEquals(ColumnPlace(720 - 216 - 400, 144 + 24, 1080 - 168 - 36, true), dense)
        val taller = BarLayout.column(1080, 720, 500, 288, side, 3f)
        assertEquals(dense.left, taller.left)
        assertEquals(dense.width, taller.width)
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
