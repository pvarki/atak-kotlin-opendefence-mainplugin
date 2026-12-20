package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.orbat.Orbat
import kotlin.test.Test
import kotlin.test.assertEquals

class MarkUnitTest {
    private val orbat = Orbat.FINNISH_RIFLE_COMPANY
    private val mine = orbat.unit("k-j1-r1")!!
    private val other = orbat.unit("k-j2-r2")!!

    @Test
    fun `a mark belongs to the unit picked, else to mine`() {
        assertEquals(MarkUnit(mine, asks = false), MarkUnit.of(orbat, mine.id, picked = null, own = null))
        assertEquals(MarkUnit(other, asks = false), MarkUnit.of(orbat, mine.id, picked = other.id, own = null))
        assertEquals(MarkUnit(mine, asks = false), MarkUnit.of(orbat, mine.id, picked = "gone", own = null), "picked, then removed")
    }

    @Test
    fun `without my unit the cell asks and nothing is guessed`() {
        val asks = MarkUnit(null, asks = true)
        assertEquals(asks, MarkUnit.of(orbat, myUnitId = null, picked = null, own = null), "unset")
        assertEquals(asks, MarkUnit.of(orbat, myUnitId = "gone", picked = null, own = null), "no longer in the ORBAT")
        assertEquals(asks, MarkUnit.of(orbat, myUnitId = null, picked = other.id, own = null), "a position after a unit mark")
    }

    @Test
    fun `while no units are published the cell never asks`() {
        assertEquals(MarkUnit(null, asks = false), MarkUnit.of(orbat, myUnitId = null, picked = null, own = null, published = false))
        assertEquals(
            MarkUnit(other, asks = false),
            MarkUnit.of(orbat, myUnitId = null, picked = other.id, own = other.id, published = false),
            "an ORBAT unit mark is still its own unit",
        )
        assertEquals(
            MarkUnit(mine, asks = false),
            MarkUnit.of(orbat, mine.id, picked = null, own = null, published = false),
            "a unit picked before stays",
        )
    }

    @Test
    fun `an ORBAT unit mark is its own unit, with or without mine`() {
        assertEquals(MarkUnit(other, asks = true), MarkUnit.of(orbat, myUnitId = null, picked = other.id, own = other.id))
        assertEquals(MarkUnit(other, asks = false), MarkUnit.of(orbat, mine.id, picked = other.id, own = other.id))
        assertEquals(MarkUnit(null, asks = true), MarkUnit.of(orbat, myUnitId = null, picked = "gone", own = "gone"), "removed")
    }

    @Test
    fun `an edit without the Unit cell keeps the mark's own unit as it came`() {
        val owning = MarkUnit.of(orbat, mine.id, picked = null, own = null)
        assertEquals(other.id, owning.saved(shows = false, kept = other.id))
        assertEquals("gone", owning.saved(shows = false, kept = "gone"), "unknown here")
        assertEquals(null, owning.saved(shows = false, kept = null), "none is never stamped")
        assertEquals(other.id, MarkUnit.of(orbat, null, null, null).saved(shows = false, kept = other.id), "nor dropped without my unit")
        assertEquals(mine.id, owning.saved(shows = true, kept = other.id), "the cell's unit where it shows")
    }

    @Test
    fun `an empty ORBAT has no unit to ask for`() {
        assertEquals(MarkUnit(null, asks = false), MarkUnit.of(Orbat.EMPTY, mine.id, picked = mine.id, own = mine.id))
    }
}
