package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShapeGlyphTest {
    @Test
    fun `a route and a drawn line are lines, other drawn shapes areas, anything else a point`() {
        assertEquals(ShapeGlyph.LINE, ShapeGlyph.of("b-m-r"))
        assertEquals(ShapeGlyph.LINE, ShapeGlyph.of("u-d-f"), "known only from history: a line")
        assertEquals(ShapeGlyph.LINE, ShapeGlyph.of("u-d-f", closed = false))
        assertEquals(ShapeGlyph.AREA, ShapeGlyph.of("u-d-f", closed = true))
        assertEquals(ShapeGlyph.LINE, ShapeGlyph.of("u-d-f-m"))
        assertEquals(ShapeGlyph.AREA, ShapeGlyph.of("u-d-r"))
        assertEquals(ShapeGlyph.AREA, ShapeGlyph.of("u-d-c-c"))
        assertEquals(ShapeGlyph.AREA, ShapeGlyph.of("u-d-c-e"))
        assertEquals(ShapeGlyph.POINT, ShapeGlyph.of("u-d-p"))
        assertEquals(ShapeGlyph.POINT, ShapeGlyph.of("u-d-p-x"))
        assertEquals(ShapeGlyph.POINT, ShapeGlyph.of("a-x-G"), "an identity no atom tells")
        assertEquals(ShapeGlyph.POINT, ShapeGlyph.of("b-m-p-s-m"), "a map point")
        assertEquals(ShapeGlyph.POINT, ShapeGlyph.of("b-m-r-x"))
        assertNull(ShapeGlyph.of(null))
    }

    @Test
    fun `a glyph takes the item's colour, opaque, unless it would vanish on the dark card`() {
        assertEquals(0xFFFF0000.toInt(), ShapeGlyph.colour(0x80FF0000.toInt()))
        assertEquals(0xFF0000FF.toInt(), ShapeGlyph.colour(0xFF0000FF.toInt()))
        assertEquals(0xFF606060.toInt(), ShapeGlyph.colour(0xFF606060.toInt()))
        assertNull(ShapeGlyph.colour(0xFF5F5F5F.toInt()))
        assertNull(ShapeGlyph.colour(0xFF000000.toInt()))
    }
}
