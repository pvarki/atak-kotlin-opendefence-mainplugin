package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.symbol.Echelon
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StatusTest {
    private val fix = Fix(HOME.lat, HOME.lon, 0)

    @Test
    fun `a status line shows only while it is true`() {
        assertEquals(emptyList(), InboxStatus.lines(fix, offline = false), "all fine: no line")
        assertEquals(listOf(StatusLine.NO_FIX), InboxStatus.lines(null, offline = false))
        assertEquals(listOf(StatusLine.NO_FIX), InboxStatus.lines(Fix(Double.NaN, 0.0, 0, noGps = true), offline = false))
        assertEquals(listOf(StatusLine.NO_GPS, StatusLine.OFFLINE), InboxStatus.lines(fix.copy(noGps = true), offline = true))
    }

    @Test
    fun `an empty list says nothing is near only from a GPS fix`() {
        assertTrue(InboxStatus.checked(fix))
        assertFalse(InboxStatus.checked(fix.copy(noGps = true)), "set by hand, or kept since GPS was lost")
        assertFalse(InboxStatus.checked(null))
        assertFalse(InboxStatus.checked(Fix(Double.NaN, 0.0, 0)))
    }

    @Test
    fun `offline counts from the first check that finds no server connected`() {
        val connection = Connection()
        assertNull(connection.update(configured = true, connected = true, now = 0))
        assertNull(connection.offlineFor(1_000))
        assertNull(connection.update(configured = true, connected = false, now = 5_000))
        assertNull(connection.update(configured = true, connected = false, now = 20_000))
        assertEquals(715_000, connection.offlineFor(720_000))
        assertEquals(0, connection.offlineFor(0), "never negative")
        assertEquals(25_000, connection.update(configured = false, connected = false, now = 30_000), "how long it was offline")
        assertNull(connection.offlineFor(40_000), "no server set up is never offline")
        connection.update(configured = true, connected = false, now = 50_000)
        assertEquals(70_000, connection.update(configured = true, connected = true, now = 120_000), "back")
        assertNull(connection.update(configured = true, connected = true, now = 135_000))
    }

    @Test
    fun `a fit leaves out points far from the group's middle, and invalid ones`() {
        val near = listOf(HOME, HOME.at(east = 2_000.0), HOME.at(north = 3_000.0))
        val stray = HOME.at(east = 40_000.0)
        assertEquals(near, Fit.points(near + stray + Point(Double.NaN, 0.0)))
        assertEquals(emptyList(), Fit.points(listOf(Point(91.0, 0.0))))
        assertEquals(listOf(stray), Fit.points(listOf(stray)))
    }

    @Test
    fun `the sheet shows the first eleven sub-units, then No sector`() {
        val units = Orbat.FINNISH_RIFLE_COMPANY.units.take(13)
        val cells = units.map { Cell(it, 0, false, null) } + Cell(null, 2, true, 1L)
        val shown = Picture(Echelon.PLATOON, cells, emptyMap()).shown
        assertEquals(units.take(Picture.MAX_CELLS) + null, shown.map { it.unit })
        val few = Picture(Echelon.PLATOON, cells.takeLast(3), emptyMap())
        assertEquals(few.cells, few.shown)
    }
}
