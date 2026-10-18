package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TargetTest {
    private val company = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.COMPANY).sidc
    private val platoon = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON).sidc
    private val orbat = Orbat.parse("k|1K|$company|\nk-j1|1J|$platoon|k\nk-j2|2J|$platoon|k")
    private val obs = Target(TargetKind.FEED, "OBS")
    private val recon = Target(TargetKind.FEED, "RECON")
    private val hq = Target(TargetKind.ROLE, "HQ")
    private val text = "k|feed|OBS\nk|feed|RECON\nk-j1|role|HQ\n*|feed|PLAN FRAGO3"

    @Test
    fun `the admin's usual targets go out as text and come back the same`() {
        val sendTo = SendTo.parse(text, orbat)!!
        assertEquals(text, sendTo.format())
        assertEquals(UnitTarget("k-j1", hq), sendTo.lines[2])
        assertEquals(UnitTarget(null, Target(TargetKind.FEED, "PLAN FRAGO3")), sendTo.lines[3])
        assertTrue(SendTo.NONE.isEmpty())
        assertEquals(listOf("OBS", "RECON", "PLAN FRAGO3"), sendTo.feeds, "the feeds, no role")
    }

    @Test
    fun `my unit's targets are its own, else its nearest parent's, else everyone's`() {
        val sendTo = SendTo.parse(text, orbat)!!
        assertEquals(listOf(hq), sendTo.forUnit(orbat, "k-j1"))
        assertEquals(listOf(obs, recon), sendTo.forUnit(orbat, "k-j2"), "the company's")
        assertEquals(listOf(obs, recon), sendTo.forUnit(orbat, "k"))
        assertEquals(listOf(Target(TargetKind.FEED, "PLAN FRAGO3")), sendTo.forUnit(orbat, null), "no unit")
        assertEquals(listOf(Target(TargetKind.FEED, "PLAN FRAGO3")), sendTo.forUnit(orbat, "gone"), "a unit not in the ORBAT")
        assertEquals(emptyList(), SendTo.NONE.forUnit(orbat, "k-j1"))
    }

    @Test
    fun `targets of units no longer in the ORBAT are dropped`() {
        val sendTo = SendTo.parse(text, orbat)!!
        val smaller = Orbat.parse("k|1K|$company|\nk-j2|2J|$platoon|k")
        assertEquals(listOf("k", "k", null), sendTo.within(smaller).lines.map { it.unit })
        assertTrue(sendTo.within(orbat) === sendTo)
        assertNull(SendTo.parse(text, smaller), "a unit that is not there")
    }

    @Test
    fun `text that is not exactly what format writes is refused`() {
        listOf(
            null,
            "",
            "k|feed|OBS\n",
            "k|feed|OBS\nk|feed|OBS",
            "k|feed| OBS",
            "k |feed|OBS",
            "k|feeds|OBS",
            "k|role|Everyone",
            "k|role|hq",
            "k|role|Team Member",
            "k|feed|OB\u200BS",
            "k|feed|" + "x".repeat(65),
            "k|feed",
            "k|feed|OBS|x",
            "bad id!|feed|OBS",
            "**|feed|OBS",
            (1..21).joinToString("\n") { "*|feed|F$it" },
        ).forEach { assertNull(SendTo.parse(it, orbat), it) }
        assertEquals(20, SendTo.parse((1..20).joinToString("\n") { "*|feed|F$it" }, orbat)?.lines?.size)
    }

    @Test
    fun `the admin picks among feeds that look like no other`() {
        val fake = "\u041E\u0412\u0405" // Cyrillic, drawn like OBS
        val writable = listOf("RECON", "OBS", fake, "RECON", " PAD", "\u041EBS")
        assertEquals(listOf("RECON"), Target.feedChoices(writable, emptySet()), "neither OBS: nothing tells them apart")
        assertEquals(listOf("OBS", "RECON"), Target.feedChoices(writable, setOf("OBS")), "the setup's own")
    }

    @Test
    fun `malformed targets are refused`() {
        assertEquals(Target(TargetKind.FEED, "OBS "), Target.of(TargetKind.FEED, "OBS "), "as Data Sync lists it")
        assertFailsWith<IllegalArgumentException> { UnitTarget(null, Target(TargetKind.FEED, "OBS ")) }
        assertNull(Target.of(TargetKind.FEED, " "))
        assertNull(Target.of(TargetKind.FEED, "\u041EBS"), "Cyrillic beside Latin")
        assertNull(Target.of(TargetKind.FEED, "OBS\u2028"), "a line separator")
        assertNull(SendTo.parse("k|feed|\u041EBS", orbat), "nor from a setup")
        assertNull(Target.of(TargetKind.ROLE, "OBS"))
        assertEquals(hq, Target.of(TargetKind.ROLE, "HQ"))
        assertFailsWith<IllegalArgumentException> { Target(TargetKind.ROLE, "Everyone") }
        assertNull(Target.of(TargetKind.ROLE, "Team Member"), "not offered")
        assertFailsWith<IllegalArgumentException> { UnitTarget("bad id!", obs) }
        assertFailsWith<IllegalArgumentException> { SendTo(listOf(UnitTarget(null, obs), UnitTarget(null, obs))) }
    }
}
