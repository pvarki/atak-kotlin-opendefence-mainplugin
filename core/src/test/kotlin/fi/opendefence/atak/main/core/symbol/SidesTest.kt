package fi.opendefence.atak.main.core.symbol

import fi.opendefence.atak.main.core.item.MarkDraft
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Favourite
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.palette.Recent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SidesTest {
    @Test
    fun `the slider puts our own side leftmost, then the contacts by threat`() {
        assertEquals(listOf(Identity.FRIEND, Identity.NEUTRAL, Identity.UNKNOWN, Identity.HOSTILE), Sides.SLIDER)
    }

    @Test
    fun `the tool opens on Unknown`() {
        assertEquals(Identity.UNKNOWN, Sides.START)
    }

    @Test
    fun `placing offers every side, Edit a contact's three and an own mark none`() {
        assertEquals(Sides.SLIDER, Sides.offered(null))
        listOf(Identity.NEUTRAL, Identity.UNKNOWN, Identity.HOSTILE).forEach {
            assertEquals(listOf(Identity.NEUTRAL, Identity.UNKNOWN, Identity.HOSTILE), Sides.offered(it), "$it")
        }
        assertEquals(emptyList(), Sides.offered(Identity.FRIEND))
    }

    @Test
    fun `only our own side picks the ORBAT's units, so a contact never moves an own unit's mark`() {
        assertTrue(Sides.picksUnits(Identity.FRIEND))
        val orbat = Orbat.FINNISH_RIFLE_COMPANY
        val squad = orbat.unit("k-j1-r1")!!
        (Sides.SLIDER - Identity.FRIEND).forEach { side ->
            assertFalse(Sides.picksUnits(side), "$side")
            // Even a contact's recent mark that names a unit comes back as its type, never as the unit.
            val recent = Recent(PaletteEntry(squad.symbol.copy(identity = side), "1R/1J"), squad.id)
            val last = MarkDraft.last(listOf(recent), orbat, Sides.picksUnits(side), { emptyList() }, null, null)
            assertEquals(Favourite(squad.symbol.copy(identity = side).type, "1R/1J"), last?.favourite, "$side")
            assertNull(last?.favourite?.uid, "$side")
        }
        val own = Recent(PaletteEntry(squad.symbol, "1R/1J"), squad.id)
        val back = MarkDraft.last(listOf(own), orbat, Sides.picksUnits(Identity.FRIEND), { emptyList() }, null, null)
        assertEquals(squad.id, back?.favourite?.unit)
    }
}
