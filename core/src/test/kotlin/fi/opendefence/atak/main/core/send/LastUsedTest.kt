package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class LastUsedTest {
    private val obs = Used(Target(TargetKind.FEED, "OBS"), "tak-8443-ssl-OBS")
    private val hq = Used(Target(TargetKind.ROLE, "HQ"))

    @Test
    fun `the last target is kept per identity and reads back the same`() {
        val last = LastUsed()
        last.used(Identity.HOSTILE, obs)
        last.used(Identity.FRIEND, hq)
        last.used(Identity.HOSTILE, hq)
        assertEquals(hq, last[Identity.HOSTILE])
        assertNull(last[Identity.NEUTRAL], "a route sent to PLAN never becomes the enemy's")
        val text = last.format()
        assertEquals("h|role|HQ|\nf|role|HQ|", text)
        val back = LastUsed.parse(text)
        assertEquals(0, back.skipped)
        assertEquals(text, back.value.format())
        last.used(Identity.UNKNOWN, obs)
        assertEquals(obs, LastUsed.parse(last.format()).value[Identity.UNKNOWN])
    }

    @Test
    fun `malformed lines are skipped and counted`() {
        listOf(
            "h|role|HQ",
            "h|role|HQ||",
            "x|role|HQ|",
            "h|team|HQ|",
            "h|role|Everyone|",
            "h|role|Team Member|",
            "h|role|HQ|tak-8443-ssl-OBS",
            "h|feed||",
            "h|feed|OBS|u|id",
            "h|feed|OBS|\u202E",
        ).forEach { assertEquals(1, LastUsed.parse(it).skipped, it) }
        assertEquals(1, LastUsed.parse("h|role|HQ|\nh|feed|OBS|").skipped, "an identity twice")
        assertEquals(1, LastUsed.parse("x".repeat(1025)).skipped)
        assertEquals(0, LastUsed.parse(null).skipped)
        assertEquals(0, LastUsed.parse("").skipped)
        assertFailsWith<IllegalArgumentException> { Used(Target(TargetKind.ROLE, "HQ"), "tak") }
    }
}
