package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.relevance.STALE_HOURS_DEFAULT
import fi.opendefence.atak.main.core.send.FeedsToFollow
import fi.opendefence.atak.main.core.send.FollowedFeed
import fi.opendefence.atak.main.core.send.SendTo
import fi.opendefence.atak.main.core.send.Target
import fi.opendefence.atak.main.core.send.TargetKind
import fi.opendefence.atak.main.core.send.UnitFeed
import fi.opendefence.atak.main.core.send.UnitTarget
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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
    fun `only a published setup offers its units to pick`() {
        assertTrue(setup.unitsPublished)
        assertFalse(Setup.BUILT_IN.unitsPublished, "the built-in ORBAT is an example")
        assertFalse(setup.copy(meta = null).unitsPublished, "a draft or a template has no meta line")
    }

    @Test
    fun `My unit is an id of a setup that publishes units only`() {
        assertNull(Setup.BUILT_IN.myUnitId("k-j1"), "the built-in ORBAT is an example")
        assertEquals("k-j1", setup.myUnitId("k-j1"))
        assertNull(setup.myUnitId(null))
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
    fun `a setup without stale hours, or at the default, means a day`() {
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
        assertEquals(SendTo.NONE, Setup.parse(this.text)!!.sendTo, "a setup without them has none")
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
    fun `feeds to follow go out last, only when there are any, and the checksum covers them`() {
        val feeds = FeedsToFollow.parse("*|RECON\nk-j1|1J LOG", orbat, emptySet())!!
        val following = setup.copy(feeds = feeds)
        val text = following.format()
        assertTrue(text.endsWith("\nodmain_palette_friendly\nodmain_feeds\n*|RECON\nk-j1|1J LOG"), text)
        assertEquals(following, Setup.parse(text))
        assertEquals(feeds, Setup.parse(text)!!.feeds)
        assertNotEquals(setup.checksum(), following.checksum())
        assertNull(Setup.parse(text.replace("|RECON", "|OBS")), "the checksum no longer matches")
        val all = following.copy(staleHours = 168, sendTo = SendTo.parse("k-j1|feed|OBS", orbat)!!).format()
        assertTrue(all.endsWith("\nstale_hours|168\nodmain_send_to\nk-j1|feed|OBS\nodmain_feeds\n*|RECON\nk-j1|1J LOG"), all)
        assertEquals(feeds, Setup.parse(all)!!.feeds)
        assertEquals(FeedsToFollow.NONE, Setup.parse(this.text)!!.feeds, "a setup without them has none")
        assertEquals(this.text, setup.copy(feeds = FeedsToFollow.NONE).format(), "none is not written")
    }

    @Test
    fun `feeds to follow that are not exactly what format writes refuse the whole setup`() {
        val plain = setup.canonical()
        listOf("", "k-j1| OBS", "k-j1|OBS\nk-j1|OBS", "nobody|OBS", "k-j1|\u041EBS", "k|OBS\nk-j1|obs", "k-j1|feed|OBS").forEach {
            assertNull(Setup.parse("$plain\nodmain_feeds\n$it"), it)
        }
        assertNull(Setup.parse("$plain\nodmain_feeds"), "a key with no feeds")
        assertNull(Setup.parse("$plain\nodmain_feeds\nk|OBS\nodmain_send_to\nk|feed|OBS"), "out of order")
        assertNull(Setup.parse("$plain\nodmain_feeds\nk|OBS\nodmain_feeds\nk|RECON"), "a key twice")
        assertEquals(listOf(UnitFeed("k", "OBS")), Setup.parse("$plain\nodmain_feeds\nk|OBS")!!.feeds.lines)
    }

    private val drones = "fi.example.atak.drones"

    @Test
    fun `plugin settings go out last, only when there are any, and the checksum covers them`() {
        val plugins = PluginSettings.parse("$drones|quotas|on\n$drones|ranges|short")!!
        val configured = setup.copy(plugins = plugins)
        val text = configured.format()
        assertTrue(text.endsWith("\nodmain_palette_friendly\nodmain_plugins\n$drones|quotas|on\n$drones|ranges|short"), text)
        assertEquals(configured, Setup.parse(text))
        assertEquals(plugins, Setup.parse(text)!!.plugins)
        assertNotEquals(setup.checksum(), configured.checksum())
        assertNull(Setup.parse(text.replace("|short", "|long")), "the checksum no longer matches")
        val all =
            configured
                .copy(
                    staleHours = 168,
                    sendTo = SendTo.parse("k-j1|feed|OBS", orbat)!!,
                    feeds = FeedsToFollow.parse("*|RECON", orbat, emptySet())!!,
                ).format()
        val order =
            "\nstale_hours|168\nodmain_send_to\nk-j1|feed|OBS\nodmain_feeds\n*|RECON\nodmain_plugins\n" +
                "$drones|quotas|on\n$drones|ranges|short"
        assertTrue(all.endsWith(order), all)
        assertEquals(plugins, Setup.parse(all)!!.plugins)
        assertEquals(PluginSettings.NONE, Setup.parse(this.text)!!.plugins, "a setup without them has none")
        assertEquals(this.text, setup.copy(plugins = PluginSettings.NONE).format(), "none is not written")
        val one = Setup(Orbat.parse("k|1K|$company|"), emptyMap(), null)
        assertEquals("f601cbec", one.copy(plugins = PluginSettings.NONE).checksum(), "the pinned checksum holds without them")
    }

    @Test
    fun `plugin settings that are not exactly what format writes refuse the whole setup`() {
        val plain = setup.canonical()
        listOf(
            "",
            "$drones|quotas| on",
            "$drones|quotas|ON",
            "$drones|Quotas|on",
            "drones|quotas|on",
            "$drones|quotas",
            "$drones|quotas|on|x",
            "$drones|quotas|on\n$drones|quotas|off",
            "$drones|ranges|short\n$drones|quotas|on",
        ).forEach { assertNull(Setup.parse("$plain\nodmain_plugins\n$it"), it) }
        assertNull(Setup.parse("$plain\nodmain_plugins"), "a key with no lines")
        assertNull(Setup.parse("$plain\nodmain_plugins\n$drones|quotas|on\nodmain_feeds\n*|OBS"), "out of order")
        assertNull(Setup.parse("$plain\nodmain_plugins\n$drones|quotas|on\nodmain_plugins\n$drones|ranges|on"), "a key twice")
        assertEquals("on", Setup.parse("$plain\nodmain_plugins\n$drones|quotas|on")!!.plugins.value(drones, "quotas"))
    }

    @Test
    fun `a copy keeps plugin settings, an ORBAT change and a template file's included`() {
        val plugins = PluginSettings.NONE.with(drones, "quotas", "on")
        val configured = setup.copy(plugins = plugins)
        assertEquals(plugins, configured.copy(meta = null).plugins)
        assertEquals(plugins, configured.copy(orbat = Orbat.FINNISH_RIFLE_COMPANY, palettes = emptyMap()).plugins, "they name no unit")
        val other = PluginSettings.NONE.with(drones, "quotas", "off")
        assertEquals(other, configured.copy(plugins = other).plugins)
        val file = Setup.parse(configured.copy(meta = null).format())!!
        assertEquals(plugins, setup.filledFrom(file).plugins, "a template file's come with it")
        assertEquals(PluginSettings.NONE, configured.filledFrom(setup.copy(meta = null)).plugins, "and a file without them has none")
        assertEquals(plugins, configured.withIds(mapOf("k" to "k2")).plugins)
        assertNotEquals(setup, configured)
    }

    @Test
    fun `a setup knows the first publish with plugin settings`() {
        val both = setup.copy(plugins = PluginSettings.NONE.with(drones, "quotas", "on"))
        assertTrue(both.firstWithPlugins(setup), "an ODMain that does not know them refuses it")
        assertFalse(both.firstWithPlugins(both))
        assertFalse(setup.firstWithPlugins(setup))
        assertFalse(setup.firstWithPlugins(both), "taking them all out is no first")
    }

    @Test
    fun `a feed to follow is a usual target exactly or looks like none`() {
        val plain = setup.canonical()
        val cyrillic = "\u041E\u0412\u0405" // OBS in Cyrillic letters alone, which Send to… shows
        listOf("*|$cyrillic", "k|obs", "k|Obs\n*|RECON").forEach {
            assertNull(Setup.parse("$plain\nodmain_send_to\n*|feed|OBS\nodmain_feeds\n$it"), it)
        }
        assertNull(Setup.parse("$plain\nodmain_send_to\nk|feed|OBS\n*|feed|obs\nodmain_feeds\n*|OBS"), "like one of a pair")
        val exact = Setup.parse("$plain\nodmain_send_to\n*|feed|OBS\nodmain_feeds\nk|OBS\n*|RECON")!!
        assertEquals(listOf("OBS", "RECON"), exact.feeds.names)
        val usual = SendTo.parse("*|feed|OBS", orbat)!!
        val lookalike = FeedsToFollow(listOf(UnitFeed(null, cyrillic)))
        assertFailsWith<IllegalArgumentException> { setup.copy(sendTo = usual, feeds = lookalike) }
        assertFailsWith<IllegalArgumentException> { setup.copy(feeds = lookalike).copy(sendTo = usual) }
        val pair = SendTo.parse("k-j1|feed|OBS\n*|feed|PLAN", orbat)!!
        val both = setup.copy(sendTo = pair, feeds = FeedsToFollow.parse("*|OBS", orbat, pair.feeds)!!)
        val kept = both.copy(orbat = Orbat.parse("k|1K|$company|"))
        assertEquals("*|feed|PLAN", kept.sendTo.format(), "taking out a usual target keeps the feeds to follow apart")
        assertEquals("*|OBS", kept.feeds.format())
    }

    @Test
    fun `feeds to follow need their units, and an ORBAT change drops those of removed units`() {
        val feeds = FeedsToFollow.parse("k-j1|OBS\n*|RECON", orbat, emptySet())!!
        assertFailsWith<IllegalArgumentException> { Setup(Orbat.parse("k|1K|$company|"), emptyMap(), null, feeds = feeds) }
        val smaller = setup.copy(feeds = feeds).copy(orbat = Orbat.parse("k|1K|$company|"))
        assertEquals("*|RECON", smaller.feeds.format())
        assertEquals(feeds, setup.copy(feeds = feeds).copy(meta = null, staleHours = 48).feeds)
    }

    @Test
    fun `my unit follows its feeds and its usual targets' feeds`() {
        val targets = SendTo.parse("k|feed|OBS\nk|role|HQ\n*|feed|PLAN", orbat)!!
        val feeds = FeedsToFollow.parse("*|RECON\nk-j1|1J LOG", orbat, targets.feeds)!!
        val both = setup.copy(sendTo = targets, feeds = feeds)
        assertEquals(
            listOf(FollowedFeed("RECON", null, false), FollowedFeed("1J LOG", "k-j1", false), FollowedFeed("OBS", null, true)),
            both.feedsFor("k-j1"),
        )
        assertEquals(listOf("RECON", "PLAN"), both.feedsFor(null).map { it.name }, "no unit: every unit's")
        assertEquals(emptyList(), setup.feedsFor("k-j1"))
    }

    @Test
    fun `a setup names its usual targets' and followed feeds`() {
        val targets = SendTo.parse("k|feed|OBS\nk|role|HQ", orbat)!!
        val both = setup.copy(sendTo = targets, feeds = FeedsToFollow.parse("*|RECON\nk-j1|OBS", orbat, targets.feeds)!!)
        assertEquals(setOf("OBS", "RECON"), both.feedNames)
        assertEquals(emptySet(), setup.feedNames)
    }

    @Test
    fun `a setup knows the first publish with feeds to follow`() {
        val both = setup.copy(feeds = FeedsToFollow.parse("*|RECON", orbat, emptySet())!!)
        assertTrue(both.firstWithFeeds(setup), "an ODMain that does not know them refuses it")
        assertFalse(both.firstWithFeeds(both))
        assertFalse(setup.firstWithFeeds(setup))
        assertFalse(setup.firstWithFeeds(both), "taking them all out is no first")
    }

    @Test
    fun `a change takes a unit over the cap when it then follows more than one round of checks, and more than before`() {
        val sixteen = FeedsToFollow((1..8).map { UnitFeed(null, "E$it") } + (1..8).map { UnitFeed("k-j1", "J$it") })
        val full = setup.copy(feeds = sixteen)
        assertEquals(emptyList(), setup.overCap(full))
        assertEquals(FeedsToFollow.MAX_UNIT, full.feedsFor("k-j1").size)
        val over = full.copy(sendTo = SendTo.parse("k-j1|feed|OBS", orbat)!!)
        assertEquals(listOf<String?>("k-j1"), full.overCap(over), "a usual target's feed is the 17th")
        assertEquals(FeedsToFollow.MAX_UNIT, over.feedsFor("k-j1").size, "a phone checks the first 16")
        assertEquals(emptyList(), full.overCap(full.copy(sendTo = SendTo.parse("k-j1|feed|J1", orbat)!!)), "one listed already counts once")
        assertEquals(listOf<String?>("k-j1"), full.overCap(full.withFeed(UnitFeed("k", "K1"))), "a line of the unit above it")
        assertEquals(emptyList(), over.overCap(over), "over already, and no further")
        assertEquals(listOf<String?>("k-j1"), over.overCap(over.withFeed(UnitFeed("k", "K1"))), "over already, and further")
        assertEquals(emptyList(), over.overCap(full), "taking one out")
        val every = setup.copy(feeds = FeedsToFollow((1..17).map { UnitFeed(null, "E$it") }))
        assertEquals(listOf(null, "k", "k-j1"), setup.overCap(every), "a phone with no unit first, then the ORBAT's order")
    }

    @Test
    fun `a unit over the cap already blocks no line for another, and every line that takes it further`() {
        val platoons = Orbat.parse("k|1K|$company|\nk-j1|1J|$platoon|k\nk-j3|3J|$platoon|k")
        val usual = SendTo.parse("k-j1|feed|OBS\nk-j1|feed|PLAN", platoons)!!
        val over = Setup(platoons, emptyMap(), null, sendTo = usual, feeds = FeedsToFollow((1..15).map { UnitFeed(null, "E$it") }))
        assertEquals(17, over.feedsFor("k-j1", Int.MAX_VALUE).size, "as an import may give it")
        assertNull(over.followRefusal(UnitFeed("k-j3", "3J LOG"), emptySet()), "3J then follows 16")
        assertNull(over.targetRefusal(UnitTarget("k-j3", Target(TargetKind.FEED, "3J LOG"))))
        val sixteen = over.withFeed(UnitFeed("k-j3", "3J LOG"))
        assertEquals(LineRefusal.TOO_MANY, sixteen.followRefusal(UnitFeed("k-j3", "3J ENG"), emptySet()), "3J's 17th")
        assertEquals(LineRefusal.TOO_MANY, over.followRefusal(UnitFeed("k", "1K INT"), emptySet()), "1J's 18th")
        assertEquals(LineRefusal.TOO_MANY, over.followRefusal(UnitFeed("k-j1", "1J LOG"), emptySet()))
        assertEquals(LineRefusal.TOO_MANY, over.targetRefusal(UnitTarget("k-j1", Target(TargetKind.FEED, "1J LOG"))))
        assertNull(over.followRefusal(UnitFeed("k-j1", "OBS"), emptySet()), "one it follows already")
    }

    @Test
    fun `the admin's page adds a feed to follow once, under the caps, and no lookalike of the setup's or the list's`() {
        val targets = SendTo.parse("k|feed|OBS", orbat)!!
        val start = setup.copy(sendTo = targets, feeds = FeedsToFollow.parse("*|RECON", orbat, targets.feeds)!!)
        val listed = setOf("RECON", "OBS", "1K INT")
        assertNull(start.followRefusal(UnitFeed("k", "1K INT"), listed))
        assertEquals("*|RECON\nk|1K INT", start.withFeed(UnitFeed("k", "1K INT")).feeds.format())
        assertNull(start.followRefusal(UnitFeed("k", "OBS"), listed), "a usual target's feed, exactly")
        assertNull(start.followRefusal(UnitFeed("k", "RECON"), listed), "a feed for one more unit")
        assertNull(start.followRefusal(UnitFeed("k", "1K CMD"), listed), "one the list does not show")
        assertEquals(LineRefusal.THERE, start.followRefusal(UnitFeed(null, "RECON"), listed))
        assertEquals(LineRefusal.NO_UNIT, start.followRefusal(UnitFeed("k-j9", "1K INT"), listed), "a unit a newer setup took out")
        assertEquals(LineRefusal.LOOKALIKE, start.followRefusal(UnitFeed("k", "obs"), emptySet()), "like a usual target's")
        assertEquals(LineRefusal.LOOKALIKE, start.followRefusal(UnitFeed("k", "Recon"), emptySet()), "like one to follow")
        assertEquals(LineRefusal.LOOKALIKE, start.followRefusal(UnitFeed("k", "1k int"), listed), "like one on the list")
        assertEquals(LineRefusal.LOOKALIKE, start.followRefusal(UnitFeed("k", "obs"), setOf("obs")), "on the list, like the setup's")
        val full = setup.copy(feeds = FeedsToFollow((1..FeedsToFollow.MAX_LINES).map { UnitFeed(null, "F$it") }))
        assertEquals(LineRefusal.FULL, full.followRefusal(UnitFeed("k", "G1"), emptySet()))
        val sixteen = setup.copy(feeds = FeedsToFollow((1..FeedsToFollow.MAX_UNIT).map { UnitFeed(null, "E$it") }))
        assertEquals(LineRefusal.TOO_MANY, sixteen.followRefusal(UnitFeed("k-j1", "J1"), emptySet()))
        assertNull(sixteen.followRefusal(UnitFeed("k-j1", "E1"), emptySet()), "one it follows already counts once")
    }

    @Test
    fun `the usual targets page adds a line once, under the caps, for a unit in the ORBAT, and no lookalike feed`() {
        val feed = { unit: String?, name: String -> UnitTarget(unit, Target(TargetKind.FEED, name)) }
        val start = setup.copy(sendTo = SendTo.parse("k|feed|OBS", orbat)!!, feeds = FeedsToFollow.parse("*|RECON", orbat, listOf("OBS"))!!)
        assertNull(start.targetRefusal(feed("k-j1", "PLAN")))
        assertEquals("k|feed|OBS\nk-j1|feed|PLAN", start.withTarget(feed("k-j1", "PLAN")).sendTo.format())
        assertNull(start.targetRefusal(feed("k-j1", "RECON")), "a feed to follow, exactly")
        assertNull(start.targetRefusal(UnitTarget("k", Target(TargetKind.ROLE, "HQ"))))
        assertEquals(LineRefusal.THERE, start.targetRefusal(feed("k", "OBS")))
        assertEquals(LineRefusal.NO_UNIT, start.targetRefusal(feed("k-j9", "PLAN")), "a unit a newer setup took out")
        assertEquals(LineRefusal.LOOKALIKE, start.targetRefusal(feed("k", "recon")), "like one to follow")
        assertEquals(LineRefusal.LOOKALIKE, start.targetRefusal(feed("k-j1", "Obs")), "like a usual target's")
        val full = setup.copy(sendTo = SendTo((1..SendTo.MAX_LINES).map { feed(null, "F$it") }))
        assertEquals(LineRefusal.FULL, full.targetRefusal(feed("k", "G1")))
        val sixteen = setup.copy(feeds = FeedsToFollow((1..FeedsToFollow.MAX_UNIT).map { UnitFeed(null, "E$it") }))
        assertEquals(LineRefusal.TOO_MANY, sixteen.targetRefusal(feed("k-j1", "OBS")), "a usual target's feed as the 17th")
        assertNull(sixteen.targetRefusal(feed("k-j1", "E1")), "one it follows already")
        assertNull(sixteen.targetRefusal(UnitTarget("k-j1", Target(TargetKind.ROLE, "HQ"))), "a role is no feed")
    }

    @Test
    fun `the largest setup format writes fits its cap`() {
        val id = { n: Int -> "u%031d".format(n) }
        val units =
            listOf("${id(0)}|${"R".repeat(24)}|$company|") +
                (1 until Orbat.MAX_UNITS).map { "${id(it)}|${"P".repeat(24)}|$platoon|${id(0)}" }
        val big = Orbat.parse(units.joinToString("\n"))
        assertEquals(Orbat.MAX_UNITS, big.units.size)
        val labels = (1..Palette.MAX_ENTRIES).joinToString("\n") { "$hostile|" + "J$it".padEnd(24, 'x') }
        val palette = Palette.parse(labels, Identity.HOSTILE, Palette(emptyList()))
        val targets = SendTo((1..SendTo.MAX_LINES).map { UnitTarget(id(it), Target(TargetKind.FEED, "T$it".padEnd(64, 'x'))) })
        val feeds = FeedsToFollow((1..FeedsToFollow.MAX_LINES).map { UnitFeed(id(it), "F$it".padEnd(64, 'x')) })
        val plugins =
            PluginSettings(
                (1..PluginSettings.MAX_LINES).map {
                    PluginSetting(
                        "fi.${"a".repeat(40)}.b",
                        "s%02d".format(it).padEnd(16, 'x'),
                        "v".repeat(16),
                    )
                },
            )
        val largest = Setup(big, mapOf(Identity.HOSTILE to palette), meta, 720, targets, feeds, plugins)
        val text = largest.format()
        assertTrue(text.length < Setup.MAX_TEXT / 2, "${text.length}")
        assertEquals(largest, Setup.parse(text))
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
