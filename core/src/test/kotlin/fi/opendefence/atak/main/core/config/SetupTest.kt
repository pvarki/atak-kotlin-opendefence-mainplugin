package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SetupTest {
    private val company = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.COMPANY).sidc
    private val platoon = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON).sidc
    private val hostile = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100").sidc
    private val orbat = Orbat.parse("k|1K|$company|\nk-j1|1J|$platoon|k")
    private val enemy = Palette.parse("$hostile|Jalka", Identity.HOSTILE, Palette(emptyList()))
    private val meta = SetupMeta(14, 1_792_245_720, "OMEGA", "ab12cd34")
    private val setup = Setup(orbat, mapOf(Identity.HOSTILE to enemy), meta)
    private val prefs = setup.toPrefs()

    @Test
    fun `a published setup goes out as preferences and comes back the same`() {
        assertEquals(Setup.KEYS, prefs.keys.toList())
        assertEquals("1|14|1792245720|OMEGA|ab12cd34|${setup.checksum()}", prefs[Setup.KEY])
        assertEquals("", prefs["odmain_palette_friendly"], "an empty palette is the built-in favourites")
        assertEquals(setup, Setup.parseStrict(prefs))
        assertEquals(enemy, Setup.parseStrict(prefs)!!.palette(Identity.HOSTILE))
    }

    @Test
    fun `the canonical text and its checksum are pinned`() {
        val one = Setup(Orbat.parse("k|1K|$company|"), emptyMap(), null)
        assertEquals(
            "odmain_orbat\nk|1K|10031000151211000000|\nodmain_palette_enemy\nodmain_palette_unknown\nodmain_palette_neutral\n" +
                "odmain_palette_friendly",
            one.canonical(),
        )
        assertEquals("f601cbec", one.checksum())
        assertTrue(Setup.KEY !in one.toPrefs(), "no meta, no meta line")
    }

    @Test
    fun `whitespace a pref import may add changes nothing`() {
        val loose = prefs + ("odmain_orbat" to " k|1K|$company| \r\n\n k-j1 | 1J |$platoon|k\n") + (Setup.KEY to " ${prefs[Setup.KEY]} ")
        assertEquals(setup, Setup.parseStrict(loose))
    }

    @Test
    fun `a set that is not whole or not strictly valid is refused`() {
        Setup.KEYS.forEach { assertNull(Setup.parseStrict(prefs - it), "without $it") }
        val refused =
            mapOf(
                "a changed text" to prefs + ("odmain_palette_enemy" to "$hostile|Jalka2"),
                "a skipped ORBAT line" to prefs + ("odmain_orbat" to prefs.getValue("odmain_orbat") + "\nx|y"),
                "another side's symbol" to prefs + ("odmain_palette_friendly" to "$hostile|Jalka"),
                "an oversized palette" to prefs + ("odmain_palette_enemy" to "$hostile|Jalka\n".repeat(6_000)),
                "no ORBAT" to prefs + ("odmain_orbat" to ""),
            )
        refused.forEach { (why, values) -> assertNull(Setup.parseStrict(values), why) }
    }

    @Test
    fun `a meta line with any bad field is refused`() {
        val sum = setup.checksum()
        listOf(
            "2|14|1792245720|OMEGA|ab12cd34|$sum", // an unknown format
            "1|014|1792245720|OMEGA|ab12cd34|$sum", // a leading zero
            "1|-1|1792245720|OMEGA|ab12cd34|$sum",
            "1|1234567890123456789|1792245720|OMEGA|ab12cd34|$sum", // 19 digits
            "1|14|x|OMEGA|ab12cd34|$sum",
            "1|14|1792245720|${"O".repeat(25)}|ab12cd34|$sum",
            "1|14|1792245720||ab12cd34|$sum",
            "1|14|1792245720|OMEGA|AB12CD34|$sum",
            "1|14|1792245720|OMEGA|ab12cd3|$sum",
            "1|14|1792245720|OMEGA|ab12cd34|${sum.uppercase()}",
            "1|14|1792245720|OMEGA|ab12cd34",
            "1|14|1792245720|OM|EGA|ab12cd34|$sum",
        ).forEach { assertNull(Setup.parseStrict(prefs + (Setup.KEY to it)), it) }
        assertEquals(setup, Setup.parseStrict(prefs + (Setup.KEY to "1|14|1792245720|OMEGA|ab12cd34|$sum")))
    }

    @Test
    fun `a meta is only made from valid fields`() {
        assertFailsWith<IllegalArgumentException> { SetupMeta(-1, 0, "OMEGA", "ab12cd34") }
        assertFailsWith<IllegalArgumentException> { SetupMeta(1, -1, "OMEGA", "ab12cd34") }
        assertFailsWith<IllegalArgumentException> { SetupMeta(1, 0, "OM|EGA", "ab12cd34") }
        assertFailsWith<IllegalArgumentException> { SetupMeta(1, 0, " OMEGA", "ab12cd34") }
        assertFailsWith<IllegalArgumentException> { SetupMeta(1, 0, "OMEGA", "ab12") }
    }

    @Test
    fun `a setup goes to private files and comes back the same`() {
        assertEquals(setup, Setup.parse(setup.format()))
        assertEquals(Setup.BUILT_IN, Setup.parse(Setup.BUILT_IN.format()))
        assertNull(Setup.parse(Setup.BUILT_IN.format())!!.meta)
    }

    @Test
    fun `private text that is not exactly a setup is refused`() {
        val text = setup.format()
        val lines = text.split('\n')
        listOf(
            null,
            "",
            "x".repeat(Setup.MAX_TEXT + 1),
            text.replace("|Jalka", "|Jalka2"), // the checksum no longer matches
            text.replace("1|14|", "1|014|"),
            lines.drop(1).joinToString("\n").replace("odmain_orbat", "odmain_palette_enemy"), // out of order
            lines.filter { it != "odmain_palette_neutral" }.joinToString("\n"), // a key missing
            "$text\nodmain_palette_friendly", // a key twice
            (listOf(lines[0]) + lines.drop(2)).joinToString("\n"), // a line before the first key
            "$text\n", // a blank line
        ).forEach { assertNull(Setup.parse(it), it?.take(60)) }
    }

    @Test
    fun `the built-in list is the Finnish rifle company and the built-in favourites`() {
        assertEquals(Orbat.FINNISH_RIFLE_COMPANY.units, Setup.BUILT_IN.orbat.units)
        assertNull(Setup.BUILT_IN.meta)
        assertTrue(
            Identity.entries.all {
                Setup.BUILT_IN
                    .palette(it)
                    .entries
                    .isEmpty()
            },
        )
    }

    @Test
    fun `a list without a meta line fills what it leaves out with the built-in list`() {
        val noOrbat = Setup.legacy(mapOf("odmain_palette_enemy" to "$hostile|Jalka"))!!
        assertEquals(Orbat.FINNISH_RIFLE_COMPANY.units, noOrbat.orbat.units)
        assertEquals(enemy, noOrbat.palette(Identity.HOSTILE))
        assertEquals(orbat.units, Setup.legacy(mapOf("odmain_orbat" to orbat.format()))!!.orbat.units)
        assertNull(Setup.legacy(mapOf("odmain_orbat" to "x|y")))
    }

    @Test
    fun `setups are equal when their meta and texts are`() {
        val same = Setup(Orbat.parse(orbat.format()), mapOf(Identity.HOSTILE to enemy, Identity.FRIEND to Palette(emptyList())), meta)
        assertEquals(setup, same)
        assertEquals(setup.hashCode(), same.hashCode())
        assertNotEquals(setup, Setup(orbat, setup.palettes, meta.copy(version = 15)))
        assertNotEquals(setup, Setup(orbat, emptyMap(), meta))
        assertNotEquals<Any>(setup, setup.canonical())
    }
}
