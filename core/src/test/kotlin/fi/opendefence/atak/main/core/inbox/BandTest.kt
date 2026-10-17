package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.inbox.Band.AREA
import fi.opendefence.atak.main.core.inbox.Band.CLOSE
import fi.opendefence.atak.main.core.inbox.Band.NEAR
import fi.opendefence.atak.main.core.inbox.Band.OUT
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BandTest {
    private val r = 2_000

    private fun band(
        dMe: Double?,
        previous: Band? = null,
        dArea: Double? = null,
        radius: Int = r,
    ) = Band.band(dMe, dArea, radius, previous)

    @Test
    fun `close enters at 500 m and leaves past 600 m`() {
        assertEquals(CLOSE, band(500.0))
        assertEquals(NEAR, band(501.0))
        assertEquals(NEAR, band(550.0, NEAR), "no entry on the margin")
        assertEquals(CLOSE, band(600.0, CLOSE))
        assertEquals(NEAR, band(600.1, CLOSE))
    }

    @Test
    fun `near enters at the radius and leaves past 1,2 radii`() {
        assertEquals(NEAR, band(2_000.0))
        assertEquals(OUT, band(2_001.0))
        assertEquals(OUT, band(2_300.0, OUT))
        assertEquals(NEAR, band(2_400.0, NEAR))
        assertEquals(OUT, band(2_400.1, NEAR))
        assertEquals(NEAR, band(5_000.0, radius = 5_000))
        assertEquals(NEAR, band(1_150.0, NEAR, radius = 1_000))
    }

    @Test
    fun `leaving close falls into near with near's margin`() {
        assertEquals(NEAR, band(2_300.0, CLOSE))
        assertEquals(OUT, band(2_500.0, CLOSE))
    }

    @Test
    fun `my unit's area enters inside and leaves 200 m out`() {
        assertEquals(AREA, band(9_000.0, dArea = 0.0))
        assertEquals(OUT, band(9_000.0, dArea = 1.0))
        assertEquals(AREA, band(9_000.0, AREA, dArea = 200.0))
        assertEquals(OUT, band(9_000.0, AREA, dArea = 200.1))
        assertEquals(AREA, band(9_000.0, NEAR, dArea = 150.0), "near falls into the area's margin")
        assertEquals(OUT, band(9_000.0, dArea = null))
    }

    @Test
    fun `the nearer band wins`() {
        assertEquals(CLOSE, band(100.0, dArea = 0.0))
        assertEquals(NEAR, band(1_000.0, dArea = 0.0))
    }

    @Test
    fun `without a fix close and near pause, and the area still works`() {
        assertEquals(CLOSE, band(null, CLOSE))
        assertEquals(NEAR, band(null, NEAR, dArea = 0.0))
        assertEquals(AREA, band(null, dArea = 0.0))
        assertEquals(AREA, band(null, AREA, dArea = 100.0))
        assertEquals(OUT, band(null, OUT))
        assertEquals(OUT, band(null))
    }

    @Test
    fun `jitter across an edge never flips the band`() {
        var band: Band? = null
        val seen = mutableListOf<Band>()
        listOf(480.0, 520.0, 590.0, 505.0, 599.0, 470.0).forEach {
            band = band(it, band)
            seen += band!!
        }
        assertEquals(List(6) { CLOSE }, seen)
    }

    @Test
    fun `closer means a lower band`() {
        assertTrue(CLOSE.closerThan(NEAR) && NEAR.closerThan(AREA) && AREA.closerThan(OUT))
        assertFalse(OUT.closerThan(AREA) || CLOSE.closerThan(CLOSE))
    }
}
