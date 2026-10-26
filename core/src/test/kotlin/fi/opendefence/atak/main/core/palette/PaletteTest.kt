package fi.opendefence.atak.main.core.palette

import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.HqTfDummy
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SectorModifier
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PaletteTest {
    private val infPlatoon = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON)
    private val tankCompany = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "120500", Echelon.COMPANY)
    private val drone = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121900")

    @Test
    fun `parses admin lines in order`() {
        val text = "${infPlatoon.sidc}|Jalkaväkijoukkue\n\n  ${tankCompany.sidc} | Tank coy  \n"
        assertEquals(
            Palette(listOf(PaletteEntry(infPlatoon, "Jalkaväkijoukkue"), PaletteEntry(tankCompany, "Tank coy"))),
            Palette.parse(text, Identity.HOSTILE, Palette.DEFAULT_ENEMY),
        )
    }

    @Test
    fun `blank, absent or oversized config falls back to the default`() {
        assertSame(Palette.DEFAULT_ENEMY, Palette.parse(null, Identity.HOSTILE, Palette.DEFAULT_ENEMY))
        assertSame(Palette.DEFAULT_ENEMY, Palette.parse(" \n \n", Identity.HOSTILE, Palette.DEFAULT_ENEMY))
        val huge = "${infPlatoon.sidc}|Inf\n".repeat(10_000)
        assertSame(Palette.DEFAULT_ENEMY, Palette.parse(huge, Identity.HOSTILE, Palette.DEFAULT_ENEMY))
    }

    @Test
    fun `skips and counts malformed lines`() {
        val friend = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON)
        val lines =
            listOf(
                "${infPlatoon.sidc}|Good",
                "${infPlatoon.sidc}", // no label
                "${infPlatoon.sidc}|", // empty label
                "${infPlatoon.sidc}|a|b", // too many fields
                "${infPlatoon.sidc}|${"x".repeat(25)}", // label too long
                "${infPlatoon.sidc}|bad\u0007bell", // control character
                "${infPlatoon.sidc}|evil‮etirw", // bidi override
                "${friend.sidc}|Friend", // wrong identity for this palette
                "10062500001101000000|Boundary", // a control measure line, not a point
                "not-a-code|Label",
                "${infPlatoon.sidc}|${"y".repeat(300)}", // line too long
            )
        val palette = Palette.parse(lines.joinToString("\n"), Identity.HOSTILE, Palette.DEFAULT_ENEMY)
        assertEquals(listOf(PaletteEntry(infPlatoon, "Good")), palette.entries)
        assertEquals(lines.size - 1, palette.skipped)
    }

    @Test
    fun `keeps at most twelve entries`() {
        val text = (1..15).joinToString("\n") { "${infPlatoon.sidc}|Inf $it" }
        val palette = Palette.parse(text, Identity.HOSTILE, Palette.DEFAULT_ENEMY)
        assertEquals(Palette.MAX_ENTRIES, palette.entries.size)
        assertEquals(3, palette.skipped)
    }

    @Test
    fun `types drop size, indicators and state, and merge`() {
        val squad = infPlatoon.copy(echelon = Echelon.SECTION, status = Status.DESTROYED, indicators = setOf(HqTfDummy.HEADQUARTERS))
        val palette = Palette(listOf(PaletteEntry(infPlatoon, "Jv"), PaletteEntry(squad, "Jv-ryhmä"), PaletteEntry(tankCompany, "Pv")))
        assertEquals(listOf(PaletteEntry(infPlatoon.type, "Jv"), PaletteEntry(tankCompany.type, "Pv")), palette.types())
    }

    @Test
    fun `a contact is offered the admin's types, then this device's recent ones, our own side the admin's alone`() {
        val admin = Palette(listOf(PaletteEntry(infPlatoon, "Jv"), PaletteEntry(tankCompany, "Pv")))
        val recents = listOf(PaletteEntry(infPlatoon.copy(echelon = Echelon.SECTION), "Jv-ryhmä"), PaletteEntry(drone, "Drone"))
        assertEquals(
            listOf(Favourite(infPlatoon.type, "Jv"), Favourite(tankCompany.type, "Pv"), Favourite(drone.type, "Drone")),
            admin.offered(Identity.HOSTILE, recents),
            "each type once, under its first label",
        )
        val friendly = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON)
        val own = Palette(listOf(PaletteEntry(friendly, "Jv")))
        assertEquals(listOf(Favourite(friendly.type, "Jv")), own.offered(Identity.FRIEND, listOf(PaletteEntry(friendly.type, "Recent"))))
    }

    @Test
    fun `defaults are types and carry the right identities`() {
        val all =
            Palette.DEFAULT_ENEMY.entries + Palette.DEFAULT_UNKNOWN.entries + Palette.DEFAULT_NEUTRAL.entries +
                Palette.DEFAULT_FRIENDLY.entries
        assertTrue(all.all { it.symbol == it.symbol.type })
        assertTrue(Palette.DEFAULT_ENEMY.entries.all { it.symbol.identity == Identity.HOSTILE && it.label.length <= 24 })
        assertTrue(Palette.DEFAULT_UNKNOWN.entries.all { it.symbol.identity == Identity.UNKNOWN && it.label.length <= 24 })
        assertTrue(Palette.DEFAULT_NEUTRAL.entries.all { it.symbol.identity == Identity.NEUTRAL && it.label.length <= 24 })
        assertTrue(Palette.DEFAULT_FRIENDLY.entries.all { it.symbol.identity == Identity.FRIEND && it.label.length <= 24 })
    }

    @Test
    fun `a palette goes out as text and comes back the same`() {
        val palette = Palette.DEFAULT_ENEMY
        assertEquals(palette.entries, Palette.parse(palette.format(), Identity.HOSTILE, Palette(emptyList())).entries)
    }

    @Test
    fun `neutral starts with civilians, authorities and a local army, as their codes`() {
        val codes =
            listOf(
                "10041100001103000000" to "Civilian",
                "10041100001104000000" to "Civilian group",
                "10041100001104000900" to "Refugees",
                "10041500001601000000" to "Car",
                "10041000002007000000" to "Police",
                "10041000002002000000" to "Border guard",
                "10041000001410000000" to "Fire & rescue",
                "10041100001110000000" to "Emergency medical",
                "10041100001104001400" to "Aid organisation",
                "10041100001102000000" to "Authority",
                "10041000001211000000" to "Infantry",
                "10041000001205000000" to "Armour",
            )
        assertEquals(codes, Palette.DEFAULT_NEUTRAL.entries.map { it.symbol.sidc to it.label })
        assertEquals(Palette.MAX_ENTRIES, Palette.DEFAULT_NEUTRAL.types().size, "refugees and a civilian group are two")
        val back = Palette.parse(Palette.DEFAULT_NEUTRAL.format(), Identity.NEUTRAL, Palette(emptyList()))
        assertEquals(Palette.DEFAULT_NEUTRAL.entries, back.entries)
    }

    @Test
    fun `a built-in favourite shows its Finnish label in Finnish, its English one otherwise`() {
        val builtIns = Identity.entries.flatMap { Palette.builtIn(it).entries }
        builtIns.forEach { entry ->
            assertEquals(entry.label, Palette.label(entry, finnish = false))
            assertTrue(Palette.label(entry, finnish = true) != entry.label, "${entry.label} has a Finnish label")
        }
        val finnish = { identity: Identity -> Palette.builtIn(identity).entries.map { Palette.label(it, finnish = true) } }
        assertEquals(listOf("Tuntematon", "Jalkaväki", "Ajoneuvo", "Lennokki"), finnish(Identity.UNKNOWN))
        assertEquals(
            listOf(
                "Siviili",
                "Siviiliryhmä",
                "Pakolaiset",
                "Siviiliauto",
                "Poliisi",
                "Rajavartija",
                "Pelastus",
                "Ensihoito",
                "Avustusjärjestö",
                "Viranomainen",
                "Jalkaväki",
                "Panssari",
            ),
            finnish(Identity.NEUTRAL),
        )
    }

    @Test
    fun `the Finnish label goes by type and English label, whatever the identity or size`() {
        val armour = PaletteEntry(tankCompany, "Armour") // the enemy's, but a company
        assertEquals("Panssari", Palette.label(armour, finnish = true))
        assertEquals("Panssari", Palette.label(armour.copy(symbol = tankCompany.copy(identity = Identity.UNKNOWN)), finnish = true))
        assertEquals("Tanks", Palette.label(armour.copy(label = "Tanks"), finnish = true), "an admin's own label")
        assertEquals("Armour", Palette.label(armour.copy(symbol = infPlatoon), finnish = true), "another type")
        val group = Palette.DEFAULT_NEUTRAL.entries[1]
        assertEquals("Siviiliryhmä", Palette.label(group, finnish = true))
        assertEquals("Refugees", Palette.label(group.copy(label = "Refugees"), finnish = true), "refugees carry their modifier")
    }

    @Test
    fun `a sector modifier the user set keeps the Finnish label`() {
        val uav = Palette.DEFAULT_ENEMY.entries.single { it.label == "UAV" }
        val recon = uav.copy(symbol = uav.symbol.toggled(SectorModifier.RECONNAISSANCE))
        assertEquals("Lennokki", Palette.label(recon, finnish = true))
        val armour = PaletteEntry(tankCompany.toggled(SectorModifier.TRACKED), "Armour")
        assertEquals("Panssari", Palette.label(armour, finnish = true))
        val refugees = Palette.DEFAULT_NEUTRAL.entries.single { it.label == "Refugees" }
        assertEquals("Pakolaiset", Palette.label(refugees.copy(symbol = refugees.symbol.toggled(SectorModifier.LEADER)), finnish = true))
        assertEquals("Lennokki", Palette.label(uav.copy(label = "Lennokki"), finnish = true), "a Finnish label is no key")
        assertEquals("Lennokki", Palette.label(uav.copy(label = "Lennokki"), finnish = false))
    }
}
