package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.relevance.LabelStatus
import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MyMarkTest {
    private val obs = Feed("tak-8443-ssl-OBS", "OBS")
    private val recon = Feed("tak-8443-ssl-RECON", "RECON")
    private val hq = RoleSend(listOf("HQ"), setOf("ANDROID-1", "ANDROID-2"), 5)
    private val now = 1_800_000_000_000L

    private fun mark(
        state: SendState = SendState.Local,
        roles: RoleSend? = null,
        identity: Identity = Identity.HOSTILE,
    ) = MyMark("odmain-1", null, MarkKind.POINT, identity, now, state, roles)

    private val every =
        listOf(
            SendState.Local,
            SendState.Sending(obs, now),
            SendState.Queued(obs, now),
            SendState.InFeed(obs, now),
            SendState.NotConfirmed(obs),
            SendState.Changed(obs),
            SendState.Removing(obs, now),
            SendState.Removed(RemovedBy.ME),
            SendState.Handed("fi.example.fires"),
        )

    @Test
    fun `before a feed it may go to any feed or role, after only its own feed again, and never twice at once`() {
        val anyFeed = every.filter { mark(it).canSendTo(recon) }
        assertEquals(listOf(SendState.Local, SendState.Handed("fi.example.fires")), anyFeed)
        assertEquals(anyFeed, every.filter { mark(it).canSendToRoles })
        val obsAgain = every.filter { mark(it).canSendTo(obs) } - anyFeed.toSet()
        assertEquals(listOf(SendState.NotConfirmed(obs), SendState.Changed(obs)), obsAgain, "try again, or send the change")
        assertEquals(
            listOf(SendState.InFeed(obs, now), SendState.NotConfirmed(obs), SendState.Changed(obs)),
            every.filter { mark(it).canUpdate },
        )
    }

    @Test
    fun `a hand-off sends nothing under its uid, so it stays open while the mark is on the map`() {
        assertEquals(
            every - setOf(SendState.Removing(obs, now), SendState.Removed(RemovedBy.ME)),
            every.filter { mark(it).canHandOff },
        )
    }

    @Test
    fun `Edit and Undo are open on my marks, locked once Data Sync stops listing the feed as writable`() {
        assertEquals(Access.OPEN, mark().access(emptySet()))
        assertEquals(Access.OPEN, mark(SendState.InFeed(obs, now)).access(setOf(obs)))
        assertEquals(Access.LOCKED, mark(SendState.InFeed(obs, now)).access(setOf(recon)))
        assertEquals(Access.LOCKED, mark(SendState.Sending(obs, now)).access(emptySet()))
        assertEquals(Access.NONE, mark(SendState.Removing(obs, now)).access(setOf(obs)))
        assertEquals(Access.NONE, mark(SendState.Removed(RemovedBy.FEED, obs)).access(setOf(obs)))
    }

    @Test
    fun `the label stays until TAK confirms it, not merely until it was sent`() {
        val labelled = every.filter { mark(it).labelled }
        assertEquals(
            listOf(
                SendState.Local,
                SendState.Sending(obs, now),
                SendState.Queued(obs, now),
                SendState.NotConfirmed(obs),
                SendState.Changed(obs),
            ),
            labelled,
        )
        assertTrue(mark(SendState.Handed("fi.example.fires"), hq).labelled)
        assertFalse(mark(SendState.InFeed(obs, null)).labelled, "handed to Data Sync, the fallback")
    }

    @Test
    fun `its label names the roles it went to, NOT SENT until confirmed, then its feed or provider`() {
        val notSent = LabelStatus.NotSent
        val inObs = LabelStatus.InFeed("OBS")
        assertEquals(
            listOf(notSent, notSent, notSent, inObs, notSent, notSent, inObs, notSent, LabelStatus.Handed("fi.example.fires")),
            every.map { mark(it).labelStatus },
        )
        val two = RoleSend(listOf("HQ", "Medic"), setOf("ANDROID-1"), 5)
        assertEquals(LabelStatus.Roles(listOf("HQ")), mark(SendState.Local, hq).labelStatus)
        assertEquals(LabelStatus.Roles(listOf("HQ", "Medic")), mark(SendState.Handed("fi.example.fires"), two).labelStatus)
        assertEquals(notSent, mark(SendState.Sending(obs, now), hq).labelStatus, "on its way to a feed: not confirmed")
        assertEquals(inObs, mark(SendState.InFeed(obs, null), hq).labelStatus)
    }

    @Test
    fun `its feed is the one it is in, or may be in`() {
        assertEquals(listOf(obs, obs, obs, obs, obs, obs), every.mapNotNull { mark(it).feed })
        assertNull(mark(SendState.Removed(RemovedBy.ME, obs)).feed, "gone from it")
    }

    @Test
    fun `enemy is hostile or unknown`() {
        assertTrue(mark(identity = Identity.UNKNOWN).enemy)
        assertFalse(mark(identity = Identity.FRIEND).enemy)
        assertFalse(mark(identity = Identity.NEUTRAL).enemy)
    }

    @Test
    fun `malformed marks and role sends are refused`() {
        assertFailsWith<IllegalArgumentException> { MyMark("bad uid", null, MarkKind.POINT, Identity.FRIEND, 0) }
        assertFailsWith<IllegalArgumentException> { MyMark("odmain-1", "bad set", MarkKind.POINT, Identity.FRIEND, 0) }
        assertFailsWith<IllegalArgumentException> { MyMark("odmain-1", null, MarkKind.POINT, Identity.FRIEND, -1) }
        assertFailsWith<IllegalArgumentException> {
            MyMark("odmain-1", null, MarkKind.POINT, Identity.FRIEND, 0, previous = Point(91.0, 0.0))
        }
        assertFailsWith<IllegalArgumentException> { mark(SendState.Handed("Fires")) }
        assertFailsWith<IllegalArgumentException> { RoleSend(listOf("Everyone"), setOf("ANDROID-1"), 0) }
        assertEquals(listOf("Team Member"), RoleSend(listOf("Team Member"), setOf("ANDROID-1"), 0).roles, "an earlier send")
        assertFailsWith<IllegalArgumentException> { RoleSend(listOf("HQ", "HQ"), setOf("ANDROID-1"), 0) }
        assertFailsWith<IllegalArgumentException> { RoleSend(emptyList(), setOf("ANDROID-1"), 0) }
        assertFailsWith<IllegalArgumentException> { RoleSend(listOf("HQ"), emptySet(), 0) }
        assertFailsWith<IllegalArgumentException> { RoleSend(listOf("HQ"), setOf("bad uid"), 0) }
        assertFailsWith<IllegalArgumentException> { RoleSend(listOf("HQ"), (0..64).map { "ANDROID-$it" }.toSet(), 0) }
        assertFailsWith<IllegalArgumentException> { RoleSend(listOf("HQ"), setOf("ANDROID-1"), -1) }
    }
}
