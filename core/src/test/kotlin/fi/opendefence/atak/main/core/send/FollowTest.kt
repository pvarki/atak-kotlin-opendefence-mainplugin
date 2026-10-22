package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FollowTest {
    private val battalion = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.BATTALION).sidc
    private val company = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.COMPANY).sidc
    private val platoon = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON).sidc
    private val orbat = Orbat.parse("p|1P|$battalion|\nk|1K|$company|p\nk-j1|1J|$platoon|k\nk-j2|2J|$platoon|k")
    private val text = "*|RECON\nk|1K INT\nk|1K CMD\nk-j2|2J LOG\np|1P ORD"
    private val cyrillic = "\u041E\u0412\u0405" // OBS in Cyrillic letters alone, which Send to… shows

    private fun parse(
        text: String?,
        usual: Collection<String> = emptySet(),
    ) = FeedsToFollow.parse(text, orbat, usual)

    private fun names(feeds: List<FollowedFeed>) = feeds.map { it.name }

    @Test
    fun `the admin's feeds to follow go out as text and come back the same`() {
        val feeds = parse(text)!!
        assertEquals(text, feeds.format())
        assertEquals(UnitFeed(null, "RECON"), feeds.lines[0])
        assertEquals(UnitFeed("k-j2", "2J LOG"), feeds.lines[3])
        assertEquals(listOf("RECON", "1K INT", "1K CMD", "2J LOG", "1P ORD"), feeds.names)
        assertEquals(listOf("RECON"), parse("*|RECON\nk|RECON")!!.names, "each feed once")
        assertTrue(FeedsToFollow.NONE.isEmpty())
        assertFalse(feeds.isEmpty())
    }

    @Test
    fun `text that is not exactly what format writes is refused`() {
        listOf(
            null,
            "",
            "k|OBS\n",
            "\nk|OBS",
            "k|OBS\nk|OBS",
            "k| OBS",
            "k|OBS ",
            "k |OBS",
            "k|OBS|x",
            "k|feed|OBS",
            "k",
            "k|",
            "|OBS",
            "**|OBS",
            "bad id!|OBS",
            "gone|OBS",
            "k|OB\u200BS",
            "k|\u041EBS",
            "k|OBS\u2028",
            "k|Direct",
            "k|" + "x".repeat(65),
            "k|OBS\nk-j1|obs",
            "*|OBS\nk|$cyrillic",
            (1..65).joinToString("\n") { "*|F$it" },
        ).forEach { assertNull(parse(it), it) }
        assertEquals(64, parse((1..64).joinToString("\n") { "*|F$it" })?.lines?.size)
        assertEquals(64, parse((1..64).joinToString("\n") { "*|" + "F$it".padEnd(64, 'x') })?.lines?.size)
    }

    @Test
    fun `a name like a usual target's feed but not it is refused`() {
        listOf("*|$cyrillic", "k|obs", "k|O B S", "*|RECON\nk|Obs").forEach { assertNull(parse(it, setOf("OBS")), it) }
        assertNull(parse("*|OBS", listOf("OBS", "obs")), "like one of a pair")
        assertEquals(listOf("OBS", "RECON"), parse("k|OBS\n*|RECON", setOf("OBS", "PLAN"))?.names, "exactly one")
        val feeds = parse("*|OBS\nk|RECON")!!
        assertTrue(feeds.apartFrom(emptyList()))
        assertTrue(feeds.apartFrom(listOf("OBS", "PLAN", "recon2")))
        assertFalse(feeds.apartFrom(listOf("Recon")))
        assertFalse(feeds.apartFrom(listOf("OBS", cyrillic)))
    }

    @Test
    fun `malformed lines are refused`() {
        assertFailsWith<IllegalArgumentException> { UnitFeed("bad id!", "OBS") }
        assertFailsWith<IllegalArgumentException> { UnitFeed(null, "OBS ") }
        assertFailsWith<IllegalArgumentException> { UnitFeed(null, "\u041EBS") }
        assertFailsWith<IllegalArgumentException> { UnitFeed(null, "Local") }
        assertFailsWith<IllegalArgumentException> { FeedsToFollow(listOf(UnitFeed(null, "OBS"), UnitFeed(null, "OBS"))) }
        assertFailsWith<IllegalArgumentException> { FeedsToFollow(listOf(UnitFeed(null, "OBS"), UnitFeed("k", "Obs"))) }
        assertFailsWith<IllegalArgumentException> { FeedsToFollow((1..65).map { UnitFeed(null, "F$it") }) }
        assertEquals(2, FeedsToFollow(listOf(UnitFeed(null, "OBS"), UnitFeed("k", "OBS"))).lines.size, "a feed for two units")
    }

    @Test
    fun `lines of units no longer in the ORBAT are dropped`() {
        val feeds = parse(text)!!
        val smaller = Orbat.parse("p|1P|$battalion|\nk|1K|$company|p")
        assertEquals(listOf(null, "k", "k", "p"), feeds.within(smaller).lines.map { it.unit })
        assertTrue(feeds.within(orbat) === feeds)
        assertFalse(feeds.fits(smaller))
        assertNull(FeedsToFollow.parse(text, smaller, emptySet()), "a unit that is not there")
    }

    @Test
    fun `my unit follows every unit's feeds, those above it from the top, its own, then its usual targets'`() {
        val feeds = parse(text)!!
        assertEquals(listOf("RECON", "1P ORD", "1K INT", "1K CMD", "2J LOG"), names(feeds.forUnit(orbat, "k-j2", emptyList())))
        assertEquals(listOf("RECON", "1P ORD", "1K INT", "1K CMD"), names(feeds.forUnit(orbat, "k-j1", emptyList())))
        assertEquals(listOf("RECON", "1P ORD"), names(feeds.forUnit(orbat, "p", emptyList())))
        assertEquals(listOf("RECON"), names(feeds.forUnit(orbat, null, emptyList())), "no unit: every unit's")
        assertEquals(listOf("RECON"), names(feeds.forUnit(orbat, "gone", emptyList())), "a unit not in the ORBAT")
        assertEquals(emptyList(), FeedsToFollow.NONE.forUnit(orbat, "k-j1", emptyList()))
        val mine = feeds.forUnit(orbat, "k-j2", listOf("OBS", "2J LOG", "RECON"))
        assertEquals(
            listOf(
                FollowedFeed("RECON", null, true),
                FollowedFeed("1P ORD", "p", false),
                FollowedFeed("1K INT", "k", false),
                FollowedFeed("1K CMD", "k", false),
                FollowedFeed("2J LOG", "k-j2", true),
                FollowedFeed("OBS", null, true),
            ),
            mine,
            "a usual target listed already is marked, not added",
        )
        assertEquals(listOf(FollowedFeed("OBS", null, true)), FeedsToFollow.NONE.forUnit(orbat, null, listOf("OBS")))
    }

    @Test
    fun `names merge exactly, never by a fold`() {
        val feeds = parse("*|RECON")!!
        val mine = feeds.forUnit(orbat, null, listOf("recon", cyrillic))
        val apart = listOf(FollowedFeed("RECON", null, false), FollowedFeed("recon", null, true), FollowedFeed(cyrillic, null, true))
        assertEquals(apart, mine)
    }

    @Test
    fun `a unit follows at most one round of subscription checks, in its order`() {
        val many = FeedsToFollow((1..10).map { UnitFeed(null, "E$it") } + (1..10).map { UnitFeed("k-j1", "J$it") })
        val mine = many.forUnit(orbat, "k-j1", listOf("OBS"))
        assertEquals(FeedsToFollow.MAX_UNIT, mine.size)
        assertEquals("J6", mine.last().name, "past the cap go my own last lines and the usual targets")
        assertEquals(21, many.forUnit(orbat, "k-j1", listOf("OBS"), Int.MAX_VALUE).size, "uncapped, to count them")
    }

    @Test
    fun `a followed feed is never logged by name`() {
        assertEquals("FollowedFeed", FollowedFeed("1K INT", "k", false).toString())
    }
}
