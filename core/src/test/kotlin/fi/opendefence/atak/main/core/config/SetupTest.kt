package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.relevance.STALE_HOURS_DEFAULT
import fi.opendefence.atak.main.core.send.SendTo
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
    private val text = setup.format()

    @Test
    fun `a published setup goes out as text and comes back the same`() {
        assertEquals("1|14|1792245720|OMEGA|ab12cd34|${setup.checksum()}", text.substringBefore('\n'))
        assertEquals(setup.canonical(), text.substringAfter('\n'))
        assertEquals(setup, Setup.parse(text))
        assertEquals(enemy, Setup.parse(text)!!.palette(Identity.HOSTILE))
        assertTrue("odmain_palette_friendly" == text.lines().last(), "an empty palette is the built-in favourites")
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
        assertEquals(one.canonical(), one.format(), "no meta, no meta line")
    }

    @Test
    fun `text that is not strictly valid is refused`() {
        val plain = setup.canonical()
        val refused =
            mapOf(
                "a skipped ORBAT line" to plain.replace("\nodmain_palette_enemy", "\nx|y\nodmain_palette_enemy"),
                "another side's symbol" to "$plain\n$hostile|Jalka",
                "a palette over its cap" to
                    plain.replace("\nodmain_palette_unknown", "\n$hostile|Jalka".repeat(12) + "\nodmain_palette_unknown"),
                "no ORBAT" to plain.lines().filter { '|' !in it || it.contains("Jalka") }.joinToString("\n"),
            )
        refused.forEach { (why, value) -> assertNull(Setup.parse(value), why) }
        assertEquals(Setup(orbat, setup.palettes, null), Setup.parse(plain))
    }

    @Test
    fun `a meta line with any bad field is refused`() {
        val sum = setup.checksum()
        val plain = setup.canonical()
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
        ).forEach { assertNull(Setup.parse("$it\n$plain"), it) }
        assertEquals(setup, Setup.parse("1|14|1792245720|OMEGA|ab12cd34|$sum\n$plain"))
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
    fun `favourites the setup leaves empty are the built-in ones`() {
        assertEquals(enemy, setup.favourites(Identity.HOSTILE))
        assertEquals(Palette.DEFAULT_FRIENDLY, setup.favourites(Identity.FRIEND))
        Identity.entries.forEach { assertEquals(Palette.builtIn(it), Setup.BUILT_IN.favourites(it)) }
        assertEquals(
            listOf(Palette.DEFAULT_ENEMY, Palette.DEFAULT_UNKNOWN, Palette.DEFAULT_NEUTRAL, Palette.DEFAULT_FRIENDLY),
            listOf(Identity.HOSTILE, Identity.UNKNOWN, Identity.NEUTRAL, Identity.FRIEND).map(Palette::builtIn),
        )
    }

    @Test
    fun `stale hours off the default go out last, and the checksum covers them`() {
        val week = setup.copy(staleHours = 168)
        val text = week.format()
        assertTrue(text.endsWith("\nodmain_palette_friendly\nodmain_settings\nstale_hours|168"), text)
        assertEquals(week, Setup.parse(text))
        assertEquals(168, Setup.parse(text)!!.staleHours)
        assertNotEquals(setup.checksum(), week.checksum())
        assertNull(Setup.parse(text.replace("stale_hours|168", "stale_hours|48")), "the checksum no longer matches")
        assertEquals(Setup(orbat, setup.palettes, null, 6), Setup.parse(Setup(orbat, setup.palettes, null, 6).format()))
    }

    @Test
    fun `a setup from before stale hours, or at the default, means a day`() {
        assertEquals(STALE_HOURS_DEFAULT, Setup.parse(text)!!.staleHours)
        assertEquals(STALE_HOURS_DEFAULT, Setup.BUILT_IN.staleHours)
        assertEquals(text, setup.copy(staleHours = STALE_HOURS_DEFAULT).format(), "the default is not written")
    }

    @Test
    fun `settings that are not exactly what format writes are refused`() {
        val plain = setup.canonical()
        listOf(
            "stale_hours|24", // the default, which is never written
            "stale_hours|0",
            "stale_hours|721",
            "stale_hours|048",
            "stale_hours|-1",
            "stale_hours| 48",
            "stale_hours|48|",
            "stale_hours|x",
            "stale_hours|48\nstale_hours|48",
            "stale_hour|48",
            "other|48",
        ).forEach { assertNull(Setup.parse("$plain\nodmain_settings\n$it"), it) }
        assertNull(Setup.parse("$plain\nodmain_settings"), "a settings key with none")
        assertNull(Setup.parse(plain.replace("odmain_palette_friendly", "odmain_settings\nstale_hours|48\nodmain_palette_friendly")))
        assertEquals(48, Setup.parse("$plain\nodmain_settings\nstale_hours|48")?.staleHours)
        assertEquals(720, Setup.parse("$plain\nodmain_settings\nstale_hours|720")?.staleHours)
        assertEquals(1, Setup.parse("$plain\nodmain_settings\nstale_hours|1")?.staleHours)
    }

    @Test
    fun `usual targets go out last, only when there are any, and the checksum covers them`() {
        val targets = SendTo.parse("k-j1|feed|OBS\n*|role|HQ", orbat)!!
        val sending = setup.copy(sendTo = targets)
        val text = sending.format()
        assertTrue(text.endsWith("\nodmain_palette_friendly\nodmain_send_to\nk-j1|feed|OBS\n*|role|HQ"), text)
        assertEquals(sending, Setup.parse(text))
        assertEquals(targets, Setup.parse(text)!!.sendTo)
        assertNotEquals(setup.checksum(), sending.checksum())
        assertNull(Setup.parse(text.replace("|OBS", "|RECON")), "the checksum no longer matches")
        val both = sending.copy(staleHours = 168).format()
        assertTrue(both.endsWith("\nodmain_settings\nstale_hours|168\nodmain_send_to\nk-j1|feed|OBS\n*|role|HQ"), both)
        assertEquals(168, Setup.parse(both)!!.staleHours)
        assertEquals(SendTo.NONE, Setup.parse(this.text)!!.sendTo, "a setup from before them has none")
    }

    @Test
    fun `usual targets that are not exactly what format writes are refused`() {
        val plain = setup.canonical()
        listOf("", "k-j1|feed| OBS", "k-j1|feed|OBS\nk-j1|feed|OBS", "nobody|feed|OBS", "k-j1|role|Everyone").forEach {
            assertNull(Setup.parse("$plain\nodmain_send_to\n$it"), it)
        }
        assertNull(Setup.parse("$plain\nodmain_send_to"), "a key with no targets")
        assertNull(Setup.parse("$plain\nodmain_send_to\nk|feed|OBS\nodmain_settings\nstale_hours|48"), "out of order")
        assertNull(Setup.parse("$plain\nodmain_send_to\nk|feed|OBS\nodmain_send_to\nk|feed|RECON"), "a key twice")
        assertNull(Setup.parse(plain.replace("odmain_palette_neutral\n", "")), "a content key left out")
        assertNull(Setup.parse("$plain\nodmain_unknown"), "a key ODMain does not know")
    }

    @Test
    fun `usual targets need their units, and an ORBAT change drops those of removed units`() {
        val targets = SendTo.parse("k-j1|feed|OBS\n*|role|HQ", orbat)!!
        assertFailsWith<IllegalArgumentException> { Setup(Orbat.parse("k|1K|$company|"), emptyMap(), null, sendTo = targets) }
        val smaller = setup.copy(sendTo = targets).copy(orbat = Orbat.parse("k|1K|$company|"))
        assertEquals("*|role|HQ", smaller.sendTo.format())
        assertEquals(targets, setup.copy(sendTo = targets).copy(meta = null).sendTo)
    }

    @Test
    fun `stale hours are an hour to 30 days, and a copy keeps them`() {
        assertFailsWith<IllegalArgumentException> { Setup(orbat, emptyMap(), null, 0) }
        assertFailsWith<IllegalArgumentException> { Setup(orbat, emptyMap(), null, 721) }
        val week = setup.copy(staleHours = 168)
        assertEquals(168, week.copy(meta = null).staleHours)
        assertEquals(168, week.copy(orbat = Orbat.FINNISH_RIFLE_COMPANY, palettes = emptyMap()).staleHours)
        assertEquals(meta, week.meta)
    }

    @Test
    fun `setups are equal when their meta and texts are`() {
        val same = Setup(Orbat.parse(orbat.format()), mapOf(Identity.HOSTILE to enemy, Identity.FRIEND to Palette(emptyList())), meta)
        assertEquals(setup, same)
        assertEquals(setup.hashCode(), same.hashCode())
        assertNotEquals(setup, Setup(orbat, setup.palettes, meta.copy(version = 15)))
        assertNotEquals(setup, Setup(orbat, emptyMap(), meta))
        assertNotEquals(setup, setup.copy(staleHours = 48))
        assertNotEquals<Any>(setup, setup.canonical())
    }
}
