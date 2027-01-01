package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SendSheetTest {
    private val obs = Feed("tak-8443-ssl-OBS", "OBS")
    private val recon = Feed("tak-8443-ssl-RECON", "RECON")
    private val plan = Feed("tak-8443-ssl-PLAN FRAGO3", "PLAN FRAGO3")
    private val alpha = Feed("tak-8443-ssl-alpha", "alpha")
    private val local = MyMark("odmain-1", null, MarkKind.POINT, Identity.HOSTILE, 0)
    private val unit = listOf(Target(TargetKind.FEED, "OBS"), Target(TargetKind.FEED, "RECON"))
    private val roles = mapOf("Team Lead" to 5, "HQ" to 2, "Medic" to 0, "Everyone" to 9, "Team Member" to 30)

    private fun sheet(
        marks: List<MyMark> = listOf(local),
        feeds: List<Feed>? = listOf(plan, recon, obs, alpha),
        mine: List<Target> = unit,
        admin: Set<String> = setOf("OBS", "RECON"),
        last: Used? = null,
        online: Boolean = true,
        roleCounts: Map<String, Int> = roles,
        inAFeed: Boolean = false,
    ) = SendSheet.of(marks, feeds, roleCounts, mine, admin, last, online, inAFeed)

    @Test
    fun `the unit's usual target is the favourite, and the feed selector lists the unit's feeds first, the rest A to Z`() {
        val s = sheet()
        assertEquals(SheetRow(Target(TargetKind.FEED, "OBS"), obs), s.usual)
        assertEquals(UsualFrom.UNIT, s.from)
        assertEquals(listOf(obs, recon), s.feeds.map { it.feed }, "the usual one too, in the admin's order")
        assertEquals(listOf(alpha, plan), s.otherFeeds.map { it.feed }, "A to Z, whatever the case")
        assertNull(s.alternative, "only when the usual one is muted")
        assertTrue(s.dataSync)
        assertNull(s.feedMute)
        assertNull(s.roleMute)
    }

    @Test
    fun `Feed › is muted without Data Sync, and Role › while nobody holds a role it offers`() {
        assertEquals(Mute.NO_DATA_SYNC, sheet(feeds = null).feedMute)
        assertNull(sheet(feeds = emptyList()).feedMute, "loaded, with no feed: its selector says so")
        assertEquals(Mute.NO_ROLE, sheet(roleCounts = mapOf("Team Member" to 30, "Everyone" to 9)).roleMute)
        assertNull(sheet(roleCounts = mapOf("Medic" to 0)).roleMute, "held, if by nobody online: its row says so")
    }

    @Test
    fun `roles are ATAK's own but Team Member, HQ first, with phones online, and a role with none is muted`() {
        val s = sheet()
        assertEquals(listOf("HQ", "Team Lead", "Medic"), s.roles.map { it.target.name })
        assertEquals(listOf(2, 5, 0), s.roles.map { it.online })
        assertEquals(listOf(null, null, Mute.NOBODY_ONLINE), s.roles.map { it.mute })
        assertEquals(List(3) { Mute.OFFLINE }, sheet(online = false).roles.map { it.mute }, "only phones online now")
        val hq = sheet(mine = listOf(Target(TargetKind.ROLE, "HQ")))
        assertEquals(SheetRow(Target(TargetKind.ROLE, "HQ"), online = 2), hq.usual)
        assertEquals(listOf("HQ", "Team Lead", "Medic"), hq.roles.map { it.target.name }, "the usual one too")
        assertEquals(listOf(alpha, obs, plan, recon), hq.feeds.map { it.feed }, "no admin feeds: all, A to Z")
    }

    @Test
    fun `an unavailable usual target is muted with its reason, and the admin's alternative is offered`() {
        val notIn = sheet(feeds = listOf(recon))
        assertEquals(SheetRow(Target(TargetKind.FEED, "OBS"), mute = Mute.NOT_IN_IT), notIn.usual)
        assertEquals(SheetRow(Target(TargetKind.FEED, "RECON"), recon), notIn.alternative)
        assertEquals(Mute.NO_DATA_SYNC, sheet(feeds = null).usual?.mute)
        assertTrue(!sheet(feeds = null).dataSync && sheet(feeds = null).feeds.isEmpty())
        val twice = sheet(feeds = listOf(obs, Feed("other-8443-ssl-OBS", "OBS")))
        assertEquals(Mute.TWO_FEEDS, twice.usual?.mute)
        assertEquals(listOf("OBS, tak", "OBS, other"), twice.feeds.map { it.label }, "the host tells them apart")
        assertEquals(Mute.NOBODY_ONLINE, sheet(mine = listOf(Target(TargetKind.ROLE, "Sniper"))).usual?.mute)
    }

    @Test
    fun `without the admin's target the last used one is the usual row, its exact contact first`() {
        val other = Feed("other-8443-ssl-OBS", "OBS")
        val last = Used(Target(TargetKind.FEED, "OBS"), other.contactUid)
        val s = sheet(feeds = listOf(obs, other), mine = emptyList(), last = last)
        assertEquals(other, s.usual?.feed)
        assertEquals(UsualFrom.LAST_USED, s.from)
        assertEquals(listOf(other, obs), s.feeds.map { it.feed }, "A to Z by the label, which names the host")
        val none = sheet(mine = emptyList())
        assertNull(none.usual)
        assertNull(none.from)
    }

    @Test
    fun `a lookalike of an admin feed is hidden and counted, and long names are cut`() {
        val long = Feed("tak-8443-ssl-" + "L".repeat(40), "L".repeat(40))
        val s = sheet(feeds = listOf(obs, Feed("x-OBS ", "OBS "), Feed("y-recon", "recon"), long))
        assertEquals(2, s.hidden)
        assertEquals(listOf(obs), s.feeds.map { it.feed })
        assertEquals(listOf(long), s.otherFeeds.map { it.feed })
        assertEquals("L".repeat(31) + "…", s.otherFeeds.single().label)
        assertEquals("PLAN ", sheet(feeds = listOf(Feed("z-PLAN ", "PLAN "))).otherFeeds.single().label, "blanks are not hidden")
    }

    @Test
    fun `Send to… hides the feed names the Inbox refuses`() {
        val cyrillic = Feed("c-OBS", "\u041E\u0412\u0405") // folds like OBS
        val mixed = Feed("m-OBS", "\u041E\u0412S") // Cyrillic O and Ve beside a Latin S
        val separator = Feed("s-PLAN", "PLAN\u2028")
        val s = sheet(feeds = listOf(obs, cyrillic, mixed, separator), mine = emptyList())
        assertEquals(listOf(obs), s.feeds.map { it.feed } + s.otherFeeds.map { it.feed })
        assertEquals(3, s.hidden)
    }

    @Test
    fun `a mark in a feed mutes the other feeds and roles, and a changed one may go to its feed again`() {
        val inObs = local.copy(state = SendState.InFeed(obs, 1))
        val s = sheet(marks = listOf(inObs))
        assertEquals(Mute.IN_A_FEED, s.usual?.mute)
        assertTrue(s.feeds.all { it.mute == Mute.IN_A_FEED } && s.roles.all { it.mute == Mute.IN_A_FEED })
        assertNull(sheet(marks = listOf(local.copy(state = SendState.Changed(obs)))).usual?.mute, "an update")
        assertTrue(sheet(marks = listOf(inObs, local)).feeds.all { it.mute == null }, "open while any mark may go")
        assertNull(sheet(marks = emptyList()).usual?.mute)
    }

    @Test
    fun `a feed send is possible only while a feed row is open`() {
        assertTrue(sheet().feedOpen)
        assertTrue(sheet(marks = emptyList()).feedOpen, "someone else's item, not in a feed")
        assertTrue(!sheet(feeds = null).feedOpen, "Data Sync is not loaded")
        assertTrue(!sheet(feeds = emptyList()).feedOpen, "loaded, with no writable feed")
        val inObs = sheet(marks = listOf(local.copy(state = SendState.InFeed(obs, 1))))
        assertNull(inObs.feedMute, "Feed › is not muted as a whole")
        assertTrue(!inObs.feedOpen, "a mark in a feed: every feed row is muted")
        assertTrue(!sheet(marks = emptyList(), inAFeed = true).feedOpen, "someone else's item already in a feed")
        val changed = sheet(marks = listOf(local.copy(state = SendState.Changed(obs))))
        assertEquals(listOf(obs), (changed.feeds + changed.otherFeeds).filter { it.mute == null }.map { it.feed })
        assertTrue(changed.feedOpen, "my mark changed in its own feed: Update OBS is open")
    }

    @Test
    fun `someone else's item goes anywhere until it is in a feed, then nowhere`() {
        val local = sheet(marks = emptyList())
        assertTrue((local.feeds + local.otherFeeds + local.roles.take(2)).all { it.mute == null } && local.usual?.mute == null)
        val inFeed = sheet(marks = emptyList(), inAFeed = true)
        assertTrue((inFeed.feeds + inFeed.otherFeeds + inFeed.roles).all { it.mute == Mute.IN_A_FEED })
        assertEquals(Mute.IN_A_FEED, inFeed.usual?.mute)
        assertEquals(Mute.IN_A_FEED, sheet(marks = emptyList(), inAFeed = true, online = false).roles.first().mute, "before offline")
        assertEquals(Mute.NOT_IN_IT, sheet(marks = emptyList(), inAFeed = true, feeds = listOf(recon)).usual?.mute)
    }
}
