package fi.opendefence.atak.main.core.bar

import kotlin.test.Test
import kotlin.test.assertEquals

class BannerLayoutTest {
    // At 1 px to the dp, the phone profile upright: a map 384 wide and 760 tall, the banner 76 tall. ATAK's lock-on-self
    // button and its zoom buttons at the map's left edge, 48 wide, from 56 to 104 and from 110 to 186 below the map's top
    // edge; boxes measure from its bottom edge. The cards' column ends 96 above the map's bottom edge, as with no bar in
    // its way.
    private val height = 760
    private val tall = 76
    private val cards = BarLayout.CARDS_DP

    private fun control(
        top: Int,
        bottom: Int,
        right: Int = 48,
        map: Int = height,
    ) = Box(left = 0, bottom = map - bottom, right = right, top = map - top)

    private val lock = control(56, 104)
    private val zoom = control(110, 186)

    @Test
    fun `with nothing in its way the banner is centred under ATAK's toolbar, a wide card's width`() {
        assertEquals(BannerPlace(12, BarLayout.TOOLBAR_DP, 360), BannerLayout.place(384, height, tall, emptyList(), cards))
    }

    @Test
    fun `upright it starts a gap right of ATAK's controls and ends where a wide card ends`() {
        val place = BannerLayout.place(384, height, tall, listOf(lock, zoom), cards)
        assertEquals(BannerPlace(48 + 8, BarLayout.TOOLBAR_DP, 384 - 12 - 56), place)
        assertEquals(384 - 12, place.left + place.width)
    }

    @Test
    fun `on its side the centred banner is clear of ATAK's controls and stays centred`() {
        val side = 330
        val controls = listOf(control(56, 104, map = side), control(110, 186, map = side))
        assertEquals(BannerPlace((780 - 400) / 2, BarLayout.TOOLBAR_DP, 400), BannerLayout.place(780, side, tall, controls, cards))
    }

    @Test
    fun `beside ATAK's controls it keeps a wide card's width cap`() {
        assertEquals(BannerPlace(56, BarLayout.TOOLBAR_DP, 400), BannerLayout.place(480, height, tall, listOf(lock, zoom), cards))
    }

    @Test
    fun `where the room beside them is too narrow to read it sits a gap below them, centred`() {
        // 320 wide: 252 beside them, under the readable 280.
        val narrow = BannerLayout.place(320, height, tall, listOf(lock, zoom), cards)
        assertEquals(BannerPlace(12, 186 + 8, 296), narrow)
        // Just wide enough beside them.
        val enough = 56 + BannerLayout.READABLE_DP + 12
        val readable = BannerLayout.place(enough, height, tall, listOf(lock, zoom), cards)
        assertEquals(BannerPlace(56, BarLayout.TOOLBAR_DP, BannerLayout.READABLE_DP), readable)
        assertEquals(186 + 8, BannerLayout.place(enough - 1, height, tall, listOf(lock, zoom), cards).top)
    }

    @Test
    fun `a short banner that clears one control but meets the next goes below both`() {
        // 30 tall: from 72 it meets the lock only; below the lock, from 112, the zoom buttons.
        assertEquals(BannerPlace(12, 186 + 8, 296), BannerLayout.place(320, height, 30, listOf(lock, zoom), cards))
    }

    @Test
    fun `only what ATAK shows where the banner would be counts`() {
        // Above the banner, in the toolbar's band, and below it.
        val above = control(0, 70)
        val below = control(72 + tall, 240)
        assertEquals(BannerPlace(12, BarLayout.TOOLBAR_DP, 360), BannerLayout.place(384, height, tall, listOf(above, below), cards))
        // Narrow enough to stay clear of a centred banner.
        val slim = control(56, 186, right = 3)
        assertEquals(BannerPlace(12, BarLayout.TOOLBAR_DP, 360), BannerLayout.place(384, height, tall, listOf(slim), cards))
    }

    @Test
    fun `in px on a 420 dpi phone upright`() {
        // 1080 px wide at 420 dpi: ATAK's lock-on-self and zoom buttons 126 px wide, their touch area.
        val density = 2.625f
        val map = 2006
        val controls = listOf(control(147, 273, right = 126, map = map), control(273, 525, right = 126, map = map))
        val place = BannerLayout.place(1080, map, 200, controls, (96 * density).toInt(), density)
        assertEquals(BannerPlace(126 + 21, 189, 1080 - 31 - 147), place)
        assertEquals(1080 - 31, place.left + place.width, "12 dp from the map's right edge")
    }

    @Test
    fun `below them only where it still ends above the cards' column`() {
        // 320 wide, too narrow beside them: below them it would end 194 + 76 = 270 below the map's top edge.
        val fits = BannerLayout.place(320, height, tall, listOf(lock, zoom), height - 270)
        assertEquals(BannerPlace(12, 186 + 8, 296), fits)
        // A pixel more and it would reach the cards' column: it stays beside them, as narrow as the map leaves it.
        val beside = BannerLayout.place(320, height, tall, listOf(lock, zoom), height - 269)
        assertEquals(BannerPlace(56, BarLayout.TOOLBAR_DP, 320 - 12 - 56), beside)
    }

    @Test
    fun `a short banner that cannot go below both stays beside them where it first met them`() {
        // 30 tall: below the lock, from 112, it meets the zoom buttons; below those it would end at 224, past 760 - 540.
        assertEquals(BannerPlace(56, BarLayout.TOOLBAR_DP, 252), BannerLayout.place(320, height, 30, listOf(lock, zoom), 540))
    }

    @Test
    fun `with no room at all beside them and none below them it is centred over them`() {
        // 68 wide: a 44 wide card, and nothing left right of the controls.
        assertEquals(BannerPlace(12, BarLayout.TOOLBAR_DP, 44), BannerLayout.place(68, height, tall, listOf(lock, zoom), 600))
    }

    @Test
    fun `in px on its side with an ATAK pane open`() {
        // The phone profile on its side at 450 dpi, as measured: the map 855 px tall, ATAK's lock-on-self button from 151
        // to 286 and its zoom buttons from 286 to 556 px below the map's top edge, 135 px wide; the banner 242 px tall.
        // ODMain's one-row bar is at the bottom, under the cards' column at 96 dp, 270 px.
        val density = 2.8125f
        val map = 855
        val controls = listOf(control(151, 286, right = 135, map = map), control(286, 556, right = 135, map = map))

        fun at(width: Int) = BannerLayout.place(width, map, 242, controls, 270, density)
        // A pane that leaves the map 978 px wide: just room enough beside them, 280 dp.
        assertEquals(BannerPlace(135 + 22, 202, 978 - 33 - 157), at(978))
        // Narrower, below them it would end at 578 + 242 = 820, over the bar: it stays beside them, narrower.
        assertEquals(BannerPlace(157, 202, 976 - 33 - 157), at(976))
        assertEquals(BannerPlace(157, 202, 780 - 33 - 157), at(780))
        // ATAK's whole left column, its compass above the lock from the map's top edge, places it alike.
        val column = listOf(control(0, 556, right = 135, map = map))
        assertEquals(BannerPlace(157, 202, 590), BannerLayout.place(780, map, 242, column, 270, density))
    }
}
