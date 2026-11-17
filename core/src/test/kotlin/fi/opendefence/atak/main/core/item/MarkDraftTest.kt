package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Favourite
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.palette.Recent
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.Graphic
import fi.opendefence.atak.main.core.symbol.HqTfDummy
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SectorModifier
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkDraftTest {
    private val infantry = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100")
    private val armour = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "120500")
    private val drone = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121900")
    private val civilians = MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110100")
    private val refugees = Favourite(civilians.copy(sectors = setOf(SectorModifier.REFUGEES)), "Refugees")
    private val aid = Favourite(civilians.copy(sectors = setOf(SectorModifier.AID_ORGANISATION)), "Aid organisation")

    // The words the popup would show: what names the mark, not how it reads.
    private fun MarkDraft.label() = label({ "kit ${it.name}" }, { "type ${it.label}" }, { "side ${it.name}" })

    @Test
    fun `a plain draft is a land unit of the side, named by the side`() {
        val plain = MarkDraft.plain(Identity.UNKNOWN)
        assertEquals(MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_UNIT, "000000"), plain.symbol)
        assertEquals("side UNKNOWN", plain.label())
        assertFalse(plain.own || plain.changed)
        assertTrue(MarkDraft.plain(Identity.FRIEND).own)
    }

    @Test
    fun `the label is the equipment that changed the symbol, else the type, else the side`() {
        val unknown = MarkDraft.plain(Identity.UNKNOWN)
        val suv = unknown.equipped(Equipment.CAR_SUV)
        assertTrue(suv.changed)
        assertEquals("kit CAR_SUV", suv.label())
        val tank = MarkDraft(armour, Favourite(armour, "Armour")).equipped(Equipment.T72)
        assertFalse(tank.changed)
        assertEquals("type Armour", tank.label(), "a T-72 does not change the symbol")
        assertEquals("T-72", tank.equipmentType)
    }

    @Test
    fun `equipment stays on a new side, as a type written in where its list lacks it`() {
        val wing = MarkDraft(drone, Favourite(drone, "Drone"), Equipment.FIXED_WING_COMBUSTION)
        val neutral = wing.reidentified(Identity.NEUTRAL)
        assertEquals(Identity.NEUTRAL, neutral.symbol.identity)
        assertEquals(Equipment.FIXED_WING_COMBUSTION, neutral.equipment, "every side's drones are the same types")
        assertEquals("Fixed wing, combustion", neutral.equipmentType)

        val off = MarkDraft(drone, Favourite(drone, "Drone"), Equipment.T72).reidentified(Identity.NEUTRAL)
        assertNull(off.equipment)
        assertEquals("T-72", off.ownType)

        val ambulance = MarkDraft.plain(Identity.NEUTRAL).equipped(Equipment.AMBULANCE)
        val hostile = ambulance.reidentified(Identity.HOSTILE)
        assertEquals(Equipment.AMBULANCE, hostile.equipment, "it made the symbol what it is")
        assertEquals(SymbolSet.LAND_EQUIPMENT, hostile.symbol.set)

        assertEquals(MarkDraft(infantry.copy(identity = Identity.UNKNOWN)), MarkDraft(infantry).reidentified(Identity.UNKNOWN))
    }

    @Test
    fun `a type picked keeps the size set here and drops the equipment`() {
        val platoon = MarkDraft(infantry.copy(echelon = Echelon.PLATOON), Favourite(infantry, "Infantry"), Equipment.T72, "own")
        val retyped = platoon.took(Favourite(armour, "Armour"))
        assertEquals(armour.copy(echelon = Echelon.PLATOON), retyped.symbol)
        assertEquals(MarkDraft(armour.copy(echelon = Echelon.PLATOON), Favourite(armour, "Armour")), retyped)
    }

    @Test
    fun `no equipment takes back what an option did to the symbol`() {
        val unknown = MarkDraft(MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_UNIT, "000000", status = Status.ANTICIPATED))
        val suv = unknown.equipped(Equipment.CAR_SUV).copy(ownType = "kept?")
        assertEquals(SymbolSet.LAND_EQUIPMENT, suv.symbol.set)
        val none = suv.equipped(null)
        assertEquals(unknown.symbol, none.symbol, "the plain unit again, its state kept")
        assertNull(none.equipment)
        assertNull(none.ownType)
        val tank = MarkDraft(armour, Favourite(armour, "Armour"), Equipment.T72)
        assertEquals(armour, tank.equipped(null).symbol, "a T-72 had not changed it")
    }

    @Test
    fun `a type written in replaces the listed equipment, and nothing clears it`() {
        val tank = MarkDraft(armour, Favourite(armour, "Armour"), Equipment.T72)
        assertEquals(tank.copy(equipment = null, ownType = "T-62"), tank.typed("T-62"))
        assertEquals(tank, tank.typed(""), "the listed equipment stays")
        assertEquals(tank, tank.copy(ownType = "T-62").typed(""))
        assertNull(tank.typed("bell\u0007"))
        assertNull(tank.typed("x".repeat(25)))
    }

    @Test
    fun `equipment that changes the symbol keeps the picked type through a modifier`() {
        val unknown = Favourite(MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_UNIT, "000000"), "Unknown")
        val suv = MarkDraft(unknown.symbol, unknown).equipped(Equipment.CAR_SUV)
        val armoured = suv.toggled(SectorModifier.ARMOURED_VEHICLE, placing = true, { error("not asked") }) { error("not asked") }
        assertEquals(unknown, armoured.favourite, "still named as picked, not after the table")
    }

    @Test
    fun `dropping what the type brought, while placing, renames it after the favourite that fits best`() {
        val draft = MarkDraft(refugees.symbol, refugees)
        val nothing = { error("not asked") }
        val turned =
            draft.toggled(
                SectorModifier.AID_ORGANISATION,
                placing = true,
                { listOf(Favourite(civilians, "Civilians"), aid) },
            ) { "?" }
        assertEquals(setOf(SectorModifier.AID_ORGANISATION), turned.symbol.sectors)
        assertEquals(aid, turned.favourite)

        val unnamed = draft.toggled(SectorModifier.REFUGEES, placing = true, { emptyList() }) { "table ${it.sidc}" }
        assertEquals(Favourite(civilians, "table ${civilians.sidc}"), unnamed.favourite, "the type itself, as the table names it")

        assertEquals(refugees, draft.toggled(SectorModifier.AID_ORGANISATION, placing = false, nothing) { "?" }.favourite, "Edit")
        assertEquals(refugees, draft.toggled(SectorModifier.LEADER, placing = true, nothing) { "?" }.favourite, "still refugees")

        val unit = MarkDraft(refugees.symbol, refugees.copy(unit = "k-j1"))
        assertEquals(refugees.copy(unit = "k-j1"), unit.toggled(SectorModifier.AID_ORGANISATION, true, nothing) { "?" }.favourite)
        val hq = MarkDraft(infantry).toggled(HqTfDummy.HEADQUARTERS, placing = true, nothing) { "?" }
        assertEquals(setOf(HqTfDummy.HEADQUARTERS), hq.symbol.indicators)
    }

    @Test
    fun `a copy is a new mark of the type, not an ORBAT unit's own`() {
        val unit = MarkDraft(infantry, Favourite(infantry, "1R/1J", "odmain-unit-k-j1-r1", "k-j1-r1"))
        assertEquals(MarkDraft(infantry, Favourite(infantry, "1R/1J")), unit.asCopy())
        assertEquals(MarkDraft(infantry), MarkDraft(infantry).asCopy())
    }

    @Test
    fun `recents keep the type and its size, not this sighting's own modifiers or count`() {
        val tracked = infantry.copy(echelon = Echelon.SQUAD, sectors = setOf(SectorModifier.TRACKED))
        assertEquals(infantry.copy(echelon = Echelon.SQUAD), MarkDraft(tracked, Favourite(infantry, "Infantry")).remembered)
        assertEquals(refugees.symbol, MarkDraft(refugees.symbol, refugees).remembered, "the type's own stay")
        assertEquals(setOf(SectorModifier.REFUGEES), MarkDraft(refugees.symbol, refugees).given)
    }

    @Test
    fun `Edit reads the type text as the listed equipment that fits, else as written`() {
        val favourite = Favourite(armour, "Armour")
        assertEquals(MarkDraft(armour, favourite, Equipment.T72), MarkDraft.of(armour, favourite, "T-72"))
        assertEquals(MarkDraft(armour, favourite, ownType = "T-62"), MarkDraft.of(armour, favourite, "T-62"))
        assertEquals(MarkDraft(armour, favourite, ownType = "Shahed"), MarkDraft.of(armour, favourite, "Shahed"), "not armour's")
        assertEquals(MarkDraft(armour, favourite), MarkDraft.of(armour, favourite, null))
    }

    @Test
    fun `the last unit mark comes back as its favourite, with its size and equipment`() {
        val platoon = infantry.copy(echelon = Echelon.PLATOON)
        val recents =
            listOf(
                Recent(PaletteEntry(Graphic.OBSERVATION_POST.symbol(Identity.HOSTILE)!!, "OP")),
                Recent(PaletteEntry(platoon, "Infantry")),
            )
        val offered = Favourite(infantry, "Infantry")
        val last = MarkDraft.last(recents, Orbat.FINNISH_RIFLE_COMPANY, false, { listOf(offered) }, Equipment.T72, "own")
        assertEquals(MarkDraft(platoon, offered, null, "own"), last, "a T-72 does not fit infantry")
        val unlisted = MarkDraft.last(recents, Orbat.FINNISH_RIFLE_COMPANY, false, { emptyList() }, null, null)
        assertEquals(Favourite(infantry, "Infantry"), unlisted?.favourite)
        val tank =
            MarkDraft.last(listOf(Recent(PaletteEntry(armour, "Armour"))), Orbat.FINNISH_RIFLE_COMPANY, false, {
                emptyList()
            }, Equipment.T72, null)
        assertEquals(Equipment.T72, tank?.equipment)
    }

    @Test
    fun `a plain mark comes back with no type, so another side never reads as this one`() {
        val plain = MarkDraft.plain(Identity.UNKNOWN)
        val recents = listOf(Recent(PaletteEntry(plain.symbol, "Unknown")))
        val last =
            MarkDraft.last(recents, Orbat.FINNISH_RIFLE_COMPANY, false, {
                Palette.DEFAULT_UNKNOWN.offered(Identity.UNKNOWN, recents.map { it.entry })
            }, null, null)
        assertEquals(plain, last)
        assertEquals("side HOSTILE", last?.reidentified(Identity.HOSTILE)?.label())

        val enemy = MarkDraft.plain(Identity.HOSTILE)
        val seen = listOf(Recent(PaletteEntry(enemy.symbol, "Enemy")))
        val back =
            MarkDraft.last(seen, Orbat.FINNISH_RIFLE_COMPANY, false, {
                Palette.DEFAULT_ENEMY.offered(Identity.HOSTILE, seen.map { it.entry })
            }, null, null)
        assertEquals(enemy, back)
        assertEquals("side UNKNOWN", back?.reidentified(Identity.UNKNOWN)?.label())
    }

    @Test
    fun `nothing placed yet, or only positions, gives no last mark`() {
        assertNull(MarkDraft.last(emptyList(), Orbat.FINNISH_RIFLE_COMPANY, true, { error("not asked") }, null, null))
        val op = Recent(PaletteEntry(Graphic.OBSERVATION_POST.symbol(Identity.FRIEND)!!, "OP"))
        assertNull(MarkDraft.last(listOf(op), Orbat.FINNISH_RIFLE_COMPANY, true, { error("not asked") }, null, null))
    }

    @Test
    fun `an ORBAT unit comes back as itself, at the size the ORBAT gives it`() {
        val orbat = Orbat.FINNISH_RIFLE_COMPANY
        val squad = orbat.unit("k-j1-r1")!!
        val own = Favourite(squad.symbol, "1R/1J", "odmain-unit-k-j1-r1", "k-j1-r1")
        val asPlatoon = Recent(PaletteEntry(squad.symbol.copy(echelon = Echelon.PLATOON), "1R/1J"), squad.id)
        val back = MarkDraft.last(listOf(asPlatoon), orbat, true, { error("not asked") }, null, null)
        assertEquals(MarkDraft(squad.symbol, own), back)

        val other = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "120500", Echelon.PLATOON)
        val retyped = Recent(PaletteEntry(other, "1R/1J"), squad.id)
        assertEquals(squad.symbol, MarkDraft.last(listOf(retyped), orbat, true, { emptyList() }, null, null)?.symbol, "in its type now")

        val notPicked = MarkDraft.last(listOf(asPlatoon), orbat, false, { emptyList() }, null, null)
        assertEquals(Favourite(squad.symbol.type, "1R/1J"), notPicked?.favourite, "a tool that picks no units")
        val gone = MarkDraft.last(listOf(asPlatoon.copy(unit = "gone")), orbat, true, { emptyList() }, null, null)
        assertNull(gone?.favourite?.unit, "no longer in the ORBAT")
    }
}
