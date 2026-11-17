package fi.opendefence.atak.main.core.symbol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GraphicTest {
    @Test
    fun `a post is a control measure point, sent as a plain map point`() {
        val op = Graphic.OBSERVATION_POST.symbol(Identity.FRIEND)!!
        assertEquals("10032500001601000000", op.sidc)
        assertEquals("b-m-p-s-m", op.cotType)
        assertEquals(op, parseSidc(op.sidc))
    }

    @Test
    fun `every item draws as a symbol, or as a styled line`() {
        Graphic.entries.forEach { graphic ->
            val symbol = graphic.symbol(Identity.FRIEND)
            if (symbol == null) {
                assertEquals(Geometry.LINE, graphic.geometry, "$graphic")
                assertNotNull(graphic.style, "$graphic")
            }
        }
    }

    @Test
    fun `only point control measures read back as points`() {
        assertTrue(Graphic.isPoint("131400"))
        assertFalse(Graphic.isPoint("270707")) // the reserve minefield is an area
        assertNull(parseSidc(Graphic.RESERVE_MINEFIELD.symbol(Identity.FRIEND)!!.sidc))
    }

    @Test
    fun `names and groups`() {
        assertEquals(
            Graphic.entries.size,
            Graphic.entries
                .map { it.short }
                .toSet()
                .size,
        )
        assertTrue(Graphic.FIGHTING_POSITION.hasGatheringPoint)
        assertFalse(Graphic.GATHERING_POINT.hasGatheringPoint)
        assertTrue(Graphic.OBSERVATION_POST.sees)
        assertFalse(Graphic.ANTI_TANK_POSITION.sees, "its firing area shows what it sees")
        assertFalse(Graphic.COPPER_LINE.sees)
        assertTrue(Graphic.ANTI_TANK_POSITION.firingArea && Graphic.ALTERNATE_POSITION.firingArea)
        assertFalse(Graphic.GATHERING_POINT.firingArea || Graphic.GUARD_POST.firingArea || Graphic.COVER_POINT.firingArea)
        assertTrue(Graphic.GUARD_POST.sees)
        assertTrue(Graphic.PATROL_LINE.coloured && !Graphic.FIBRE_LINE.coloured)
        assertEquals(
            MilSymbol(Identity.FRIEND, SymbolSet.CONTROL, "131300"),
            Graphic.COVER_POINT.symbol(Identity.FRIEND),
            "a point of interest",
        )
        assertEquals(MilSymbol(Identity.HOSTILE, SymbolSet.CONTROL, "291000"), Graphic.FIGHTING_POSITION.symbol(Identity.HOSTILE))
        assertEquals("5G", Graphic.CELLULAR.type)
    }

    @Test
    fun `no two points or lines look alike but positions, and what does is named apart`() {
        val drawn = Graphic.entries.filter { it.symbol(Identity.FRIEND) != null }
        val (areas, others) = drawn.partition { it.geometry == Geometry.AREA }
        // APP-6D has one fighting position: an alternate and a supplementary one are told apart by their names.
        val (positions, rest) = others.partition { it.hasGatheringPoint }
        val symbols = rest.map { it.symbol(Identity.FRIEND)!!.sidc }
        assertEquals(symbols.size, symbols.toSet().size, "the anti-tank and the firing position above all")
        assertEquals(positions.size, positions.map { it.short }.toSet().size)
        assertEquals(areas.size, areas.map { it.symbol(Identity.FRIEND)!!.sidc to it.short }.toSet().size)
    }

    @Test
    fun `each kind has its own catalogue`() {
        assertEquals(Catalogue.ROUTE, Graphic.HALT_AREA.catalogue)
        assertEquals(Catalogue.POSITION, Graphic.GUARD_POST.catalogue)
        assertTrue(Graphic.ROUTE.navigable && Graphic.DIRECTION_OF_ATTACK.tipFirst && Graphic.AXIS_OF_ADVANCE.axis)
        assertTrue(Graphic.REST_AREA.stationsUnits && !Graphic.ASSEMBLY_AREA.stationsUnits)
        assertFalse(Graphic.ROUTE.hasGatheringPoint || Graphic.ROUTE.firingArea)
        assertEquals(Catalogue.AREA, Graphic.PHASE_LINE.catalogue)
        assertTrue(Graphic.SUPPORT_BY_FIRE.supportByFire && Graphic.OBJECTIVE.prefixed && !Graphic.BOUNDARY.prefixed)
    }

    @Test
    fun `the enemy draws everything but what is ours by nature`() {
        assertTrue(Graphic.FIGHTING_POSITION.placeableBy(Identity.HOSTILE))
        assertTrue(Graphic.AXIS_OF_ADVANCE.placeableBy(Identity.UNKNOWN))
        assertFalse(Graphic.COVER_POINT.placeableBy(Identity.HOSTILE))
        assertFalse(Graphic.ROUTE.placeableBy(Identity.NEUTRAL))
        assertTrue(Graphic.GATHERING_POINT.placeableBy(Identity.FRIEND))
        Catalogue.entries.forEach { catalogue ->
            assertTrue(Graphic.entries.any { it.catalogue == catalogue && it.placeableBy(Identity.HOSTILE) }, "$catalogue")
        }
    }

    @Test
    fun `a position is named by its abbreviation and, on our side, its unit`() {
        assertEquals("OP 1R/1J", Graphic.OBSERVATION_POST.name("1R/1J", own = true))
        assertEquals("OP", Graphic.OBSERVATION_POST.name(null, own = true), "no unit")
        assertEquals("AS", Graphic.FIGHTING_POSITION.name("1R/1J", own = false), "the enemy's is not my unit's")
        assertEquals("TULIALUE AS 1R/1J", Graphic.firingAreaName(Graphic.FIGHTING_POSITION.name("1R/1J", own = true)))
    }

    @Test
    fun `a prefixed graphic's designation is its typed name, else our own unit's`() {
        assertEquals("ALFA", Graphic.OBJECTIVE.designation("ALFA", "1J", own = true))
        assertEquals("1J", Graphic.OBJECTIVE.designation(null, "1J", own = true))
        assertEquals("", Graphic.OBJECTIVE.designation(null, "1J", own = false), "never my unit on the enemy's")
        assertEquals("", Graphic.PHASE_LINE.designation(null, null, own = true))
        assertNull(Graphic.BOUNDARY.designation("ALFA", "1J", own = true), "not prefixed: its whole name")
    }

    @Test
    fun `recent positions read back as written, newest first, once each`() {
        val recent = Graphic.withUse(listOf(Graphic.CHECKPOINT, Graphic.OBSERVATION_POST), Graphic.OBSERVATION_POST, 8)
        assertEquals(listOf(Graphic.OBSERVATION_POST, Graphic.CHECKPOINT), recent)
        assertEquals(recent, Graphic.parseRecent(Graphic.formatRecent(recent)))
        assertEquals(listOf(Graphic.CHECKPOINT), Graphic.parseRecent("NOT_ONE,CHECKPOINT,"))
        assertEquals(emptyList(), Graphic.parseRecent(null))
        assertEquals(listOf(Graphic.GUARD_POST), Graphic.withUse(recent, Graphic.GUARD_POST, 1))
    }
}
