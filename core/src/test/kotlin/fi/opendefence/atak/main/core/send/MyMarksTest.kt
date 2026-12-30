package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.handoff.Call
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.relevance.LabelStatus
import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class MyMarksTest {
    private val obs = Feed("tak-8443-ssl-OBS", "OBS")
    private val recon = Feed("tak-8443-ssl-RECON", "RECON")
    private val server = "tak:8089:ssl"
    private val t0 = 1_800_000_000_000L
    private val up = Link(now = 0, since = 0) // a link up, with no send handed over under it to tell anything
    private val marks = MyMarks()

    private fun place(
        uid: String = "odmain-1",
        identity: Identity = Identity.HOSTILE,
        setId: String? = null,
        at: Long = t0,
    ) = marks.place(uid, setId, MarkKind.POINT, identity, at)

    private fun state(uid: String = "odmain-1") = marks[uid]?.state

    // A provider's `sent`, its key checked: to a HAND TO entry, or to a Send to… row ([send]).
    private fun sent(
        uid: String = "odmain-1",
        provider: String = "fi.example.fires",
        send: Boolean = false,
    ) = marks.handed(Call("0a".repeat(16), provider, Topic("fires"), uid, 1, t0, "6b".repeat(16), send))

    @Test
    fun `a placed mark is only here, and a feed send waits for TAK's notice`() {
        assertEquals(SendState.Local, place().state)
        assertTrue("odmain-1" in marks)
        assertTrue(marks.sending("odmain-1", obs, t0 + 1))
        assertEquals(SendState.Sending(obs, t0 + 1), state())
        assertFalse(marks.sending("odmain-1", obs, t0 + 2), "no repeat while sending")
        assertTrue(marks.confirmAdded("odmain-1", server, "OBS", t0 + 3))
        assertEquals(SendState.InFeed(obs, t0 + 3), state())
        assertFalse(marks.sending("odmain-1", recon, t0 + 4), "one feed per mark")
        assertTrue(marks.sending("odmain-1", obs, t0 + 4), "Edit re-publishes it")
        assertFalse(marks.sending("nobody", obs, t0))
    }

    @Test
    fun `a send on a path with no notice is in its feed unconfirmed, and no tick times it out`() {
        place()
        marks.sending("odmain-1", obs, t0)
        assertTrue(marks.sentWithoutNotice("odmain-1", obs))
        assertEquals(SendState.InFeed(obs, null), state())
        assertFalse(marks["odmain-1"]!!.labelled)
        assertEquals(LabelStatus.InFeed("OBS"), marks["odmain-1"]!!.labelStatus)
        assertEquals(emptyList(), marks.tick(t0 + MyMarks.TIMEOUT_MS + 1, link = up))
        assertEquals(emptyList(), marks.tick(t0 + MyMarks.SET_TIMEOUT_MS + 1, link = null))
        assertEquals(SendState.InFeed(obs, null), state())
        assertFalse(marks.sentWithoutNotice("odmain-1", obs), "it is no longer sending")
        assertTrue(marks.confirmAdded("odmain-1", server, "OBS", t0 + 9), "a notice that does come still confirms")
        assertEquals(SendState.InFeed(obs, t0 + 9), state())
    }

    @Test
    fun `only a mark sending to that feed is taken as sent without a notice`() {
        place("odmain-1")
        assertFalse(marks.sentWithoutNotice("nobody", obs), "unknown")
        assertFalse(marks.sentWithoutNotice("odmain-1", obs), "only here")
        assertEquals(SendState.Local, state())
        marks.sending("odmain-1", obs, t0)
        assertFalse(marks.sentWithoutNotice("odmain-1", recon), "another feed")
        assertEquals(SendState.Sending(obs, t0), state())
        place("odmain-2")
        marks.sending("odmain-2", obs, t0)
        marks.confirmAdded("odmain-2", server, "OBS", t0)
        marks.removing("odmain-2", t0 + 1)
        assertFalse(marks.sentWithoutNotice("odmain-2", obs), "removing")
        assertEquals(SendState.Removing(obs, t0 + 1), state("odmain-2"))
    }

    @Test
    fun `no notice in time is not confirmed, offline it is held, and Try again sends once more`() {
        place()
        marks.sending("odmain-1", obs, t0)
        assertEquals(emptyList(), marks.tick(t0 + MyMarks.TIMEOUT_MS - 1, link = up))
        assertEquals(listOf("odmain-1"), marks.tick(t0 + MyMarks.TIMEOUT_MS, link = up))
        assertEquals(SendState.NotConfirmed(obs), state())
        assertFalse(marks.sending("odmain-1", recon, t0), "it may be in OBS")
        assertTrue(marks.sending("odmain-1", obs, t0 + 1), "Try again")
        assertEquals(listOf("odmain-1"), marks.tick(t0 + 2, link = null))
        assertEquals(SendState.Queued(obs, Held.AGAIN), state())
        assertEquals(emptyList(), marks.tick(t0 + 3, link = null))
        assertEquals(emptyList(), marks.tick(t0 + 4, link = up), "a held mark waits for the flush, not for a clock")
        assertEquals(emptyList(), marks.tick(t0 + 5, link = null))
        assertEquals(emptyList(), marks.tick(t0 + 10 * 60_000L, link = up))
        assertEquals(SendState.Queued(obs, Held.AGAIN), state())
    }

    // A send handed over at [handed] on the monotonic clock, the link up since [since], and the tick at [at] after it:
    // the feeds it told, with the state the mark ends in.
    private fun told(
        handed: Long? = 1_000,
        since: Long? = 500,
        wait: Long = MyMarks.TIMEOUT_MS,
        wall: Long = t0 + MyMarks.TIMEOUT_MS,
    ): List<Feed> {
        val told = mutableListOf<Feed>()
        marks.sending("odmain-1", obs, t0, elapsed = handed)
        val link = since?.let { Link(now = 1_000 + wait, since = it) }
        marks.tick(wall, link) { told += it }
        return told
    }

    @Test
    fun `a send that waited its time online in this run tells its feed, and only then`() {
        place()
        assertEquals(listOf(obs), told())
        assertEquals(SendState.NotConfirmed(obs), state())
        assertEquals(emptyList(), marks.tick(t0 + 2 * MyMarks.TIMEOUT_MS, link = up), "told once, as it ends")
    }

    @Test
    fun `a send handed over before the link came up, or with no clock, tells nothing`() {
        place()
        assertEquals(emptyList(), told(since = 1_001), "the link came up after the send")
        assertEquals(SendState.NotConfirmed(obs), state())
        val link = Link(now = 2_000 + MyMarks.TIMEOUT_MS, since = 1)
        assertTrue(marks.sending("odmain-1", obs, t0 + 1))
        assertEquals(listOf("odmain-1"), marks.tick(t0 + 1 + MyMarks.TIMEOUT_MS, link) { fail("handed with no clock: told $it") })
    }

    @Test
    fun `a send read back from the preference tells nothing`() {
        marks.restore(MyMark("odmain-1", null, MarkKind.POINT, Identity.HOSTILE, t0, SendState.Sending(obs, t0)))
        val link = Link(now = 5_000 + MyMarks.TIMEOUT_MS, since = 1)
        assertEquals(listOf("odmain-1"), marks.tick(t0 + MyMarks.TIMEOUT_MS, link) { fail("told $it") })
        assertEquals(SendState.NotConfirmed(obs), state())
    }

    @Test
    fun `a jump of the wall clock says nothing of the feed, the monotonic wait does`() {
        place()
        assertEquals(emptyList(), told(wait = 10_000, wall = t0 + 60 * 60_000L), "the clock jumped ahead")
        assertEquals(SendState.NotConfirmed(obs), state(), "as it always did")
        assertTrue(marks.sending("odmain-1", obs, t0 + 1, elapsed = 1_000))
        assertEquals(listOf("odmain-1"), marks.tick(t0 - 1, Link(now = 11_000, since = 500)) { fail("told $it") }, "set back")
        assertTrue(marks.sending("odmain-1", obs, t0 + 2, elapsed = 1_000))
        assertEquals(emptyList(), marks.tick(t0 + 3, Link(now = 1_000 + MyMarks.TIMEOUT_MS - 1, since = 500)) { fail("told $it") })
        assertEquals(
            listOf("odmain-1"),
            marks.tick(t0 + 4 + MyMarks.TIMEOUT_MS, Link(now = 1_000 + MyMarks.TIMEOUT_MS, since = 500)) { assertEquals(obs, it) },
        )
    }

    @Test
    fun `a send held again offline, or still waiting, tells nothing`() {
        place()
        assertEquals(emptyList(), told(since = null, wall = t0 + 2))
        assertEquals(SendState.Queued(obs, Held.AGAIN), state())
        assertEquals(emptyList(), told(wait = MyMarks.TIMEOUT_MS - 1, wall = t0 + MyMarks.TIMEOUT_MS - 1))
        assertEquals(SendState.Sending(obs, t0, elapsed = 1_000), state(), "it is still waiting")
    }

    @Test
    fun `a set waits its longer time before it tells`() {
        place("odmain-1", setId = "set-1")
        place("odmain-2", setId = "set-1")
        marks.sending("odmain-1", obs, t0, elapsed = 1_000)
        marks.sending("odmain-2", recon, t0, elapsed = 1_000)
        val told = mutableListOf<Feed>()
        marks.tick(t0 + MyMarks.SET_TIMEOUT_MS, Link(now = 1_000 + MyMarks.SET_TIMEOUT_MS - 1, since = 500)) { told += it }
        assertEquals(emptyList(), told)
        assertEquals(SendState.NotConfirmed(obs), state(), "the wall clock ran out")
        marks.sending("odmain-1", obs, t0 + 1, elapsed = 1_000)
        marks.tick(t0 + 1 + MyMarks.SET_TIMEOUT_MS, Link(now = 1_000 + MyMarks.SET_TIMEOUT_MS, since = 500)) { told += it }
        assertEquals(listOf(obs), told)
    }

    @Test
    fun `a send made offline is held, and goes again from held`() {
        place()
        assertTrue(marks.sending("odmain-1", obs, t0, online = false))
        assertEquals(SendState.Queued(obs), state())
        assertTrue(marks.sending("odmain-1", obs, t0 + 1, online = true))
        assertEquals(SendState.Sending(obs, t0 + 1), state())
        marks.tick(t0 + 2, link = null)
        assertEquals(SendState.Queued(obs, Held.AGAIN), state())
        assertFalse(marks.sending("odmain-1", recon, t0 + 3, online = true), "a held mark goes to its own feed only")
        assertEquals(SendState.Queued(obs, Held.AGAIN), state())
    }

    @Test
    fun `the held marks come by feed, and one whose feed went is not confirmed`() {
        place("odmain-1")
        place("odmain-2")
        place("odmain-3")
        place("odmain-4")
        marks.sending("odmain-1", obs, t0, online = false)
        marks.sending("odmain-2", recon, t0, online = false)
        marks.sending("odmain-3", obs, t0, online = false)
        assertEquals(
            mapOf(obs to listOf("odmain-1", "odmain-3"), recon to listOf("odmain-2")),
            marks.queued().mapValues { (_, held) -> held.map { it.uid } },
        )
        assertTrue(marks.unheld("odmain-1"))
        assertEquals(SendState.NotConfirmed(obs), state("odmain-1"))
        assertFalse(marks.unheld("odmain-1"), "no longer held")
        assertFalse(marks.unheld("odmain-4"), "only here")
        assertFalse(marks.unheld("nobody"))
        assertEquals(listOf("odmain-3"), marks.queued().getValue(obs).map { it.uid })
    }

    @Test
    fun `an edit in a feed sends an update, and keeps saying so`() {
        place()
        marks.sending("odmain-1", obs, t0)
        marks.confirmAdded("odmain-1", server, "OBS", t0 + 1)
        assertTrue(marks.sending("odmain-1", obs, t0 + 2))
        assertEquals(SendState.Sending(obs, t0 + 2, update = true), state())
        assertEquals(listOf("odmain-1"), marks.tick(t0 + 3, link = null))
        assertEquals(SendState.Queued(obs, Held.UPDATE), state())
        assertTrue(marks.sending("odmain-1", obs, t0 + 4), "goes again from held")
        assertEquals(SendState.Sending(obs, t0 + 4, update = true), state())
        assertEquals(listOf("odmain-1"), marks.tick(t0 + 4 + MyMarks.TIMEOUT_MS, link = up))
        assertEquals(SendState.NotConfirmed(obs, true), state())
        assertTrue(marks.sending("odmain-1", obs, t0 + 5, online = false), "Try again, offline")
        assertEquals(SendState.Queued(obs, Held.UPDATE), state())
        assertTrue(marks.unheld("odmain-1"))
        assertEquals(SendState.NotConfirmed(obs, true), state(), "the feed went, the older version is still there")
        assertTrue(marks.sending("odmain-1", obs, t0 + 6))
        assertEquals(SendState.Sending(obs, t0 + 6, update = true), state())
    }

    @Test
    fun `a first send placed again may go again, a held one stays held`() {
        place("odmain-1")
        marks.sending("odmain-1", obs, t0)
        place("odmain-2")
        marks.sending("odmain-2", obs, t0, online = false)
        place("odmain-3")
        marks.sending("odmain-3", obs, t0)
        marks.confirmAdded("odmain-3", server, "OBS", t0)
        listOf("odmain-1", "odmain-2", "odmain-3").forEach { place(it, at = t0 + 9) }
        assertEquals(SendState.NotConfirmed(obs), state("odmain-1"))
        assertEquals(SendState.Queued(obs), state("odmain-2"))
        assertEquals(SendState.Changed(obs), state("odmain-3"))
        assertTrue(marks.sending("odmain-1", obs, t0 + 10), "placed again, it may go again")
        assertEquals(SendState.Sending(obs, t0 + 10), state("odmain-1"), "still a first send")
    }

    @Test
    fun `Edit's send of a mark in its feed is an update, of a set too`() {
        listOf("odmain-1", "odmain-2", "odmain-3").forEach { place(it, setId = "set-1") }
        listOf("odmain-1", "odmain-2").forEach {
            marks.sending(it, obs, t0, together = 3)
            marks.confirmAdded(it, server, "OBS", t0)
        }
        marks.sending("odmain-3", obs, t0, together = 3)
        listOf("odmain-1", "odmain-2").forEach { assertTrue(marks.sending(it, obs, t0 + 1, together = 2), it) }
        assertEquals(SendState.Sending(obs, t0 + 1, false, true), state("odmain-1"))
        assertEquals(SendState.Sending(obs, t0 + 1, false, true), state("odmain-2"))
        assertFalse(marks.sending("odmain-3", obs, t0 + 1, together = 2), "a first send under way is refused")
        assertEquals(SendState.Sending(obs, t0, batch = false), state("odmain-3"))
    }

    @Test
    fun `an edit saved while its send is under way goes again`() {
        place()
        marks.sending("odmain-1", obs, t0)
        assertFalse(marks.sending("odmain-1", obs, t0 + 1), "Send to… does not repeat it")
        assertFalse(marks.sending("odmain-1", recon, t0 + 1, edit = true), "never a second feed")
        assertEquals(SendState.Sending(obs, t0), state(), "refused, nothing changed")
        assertTrue(marks.sending("odmain-1", obs, t0 + 2, edit = true), "the edit goes after the first send")
        assertEquals(SendState.Sending(obs, t0 + 2), state(), "still a first send: the feed holds no version")
        assertTrue(marks.sending("odmain-1", obs, t0 + 3, edit = true, online = false), "the server went before it")
        assertEquals(SendState.Queued(obs, Held.AGAIN), state())

        assertFalse(marks.confirmAdded("odmain-1", server, "OBS", t0 + 4), "a held send goes at the flush, whatever a notice says")
        assertEquals(SendState.Queued(obs, Held.AGAIN), state())
        marks.sending("odmain-1", obs, t0 + 5)
        marks.confirmAdded("odmain-1", server, "OBS", t0 + 5)
        assertTrue(marks.sending("odmain-1", obs, t0 + 6, edit = true), "a second edit after the first")
        assertEquals(SendState.Sending(obs, t0 + 6, false, true), state(), "the feed holds the older version")
    }

    @Test
    fun `a notice never confirms a mark held for a server, so the flush still sends it`() {
        place()
        place("odmain-2")
        marks.sending("odmain-1", obs, t0, online = false)
        marks.sending("odmain-2", obs, t0)
        marks.confirmAdded("odmain-2", server, "OBS", t0 + 1)
        marks.sending("odmain-2", obs, t0 + 2, edit = true, online = false)
        assertEquals(SendState.Queued(obs), state())
        assertEquals(SendState.Queued(obs, Held.UPDATE), state("odmain-2"))
        assertFalse(marks.confirmAdded("odmain-1", server, "OBS", t0 + 3), "a first send held")
        assertFalse(marks.confirmAdded("odmain-2", server, "OBS", t0 + 3), "an update held")
        assertEquals(listOf("odmain-1", "odmain-2"), marks.queued().getValue(obs).map { it.uid })
    }

    @Test
    fun `an edit opens nothing but its own send under way`() {
        place()
        marks.sending("odmain-1", obs, t0)
        marks.confirmAdded("odmain-1", server, "OBS", t0 + 1)
        assertTrue(marks.removing("odmain-1", t0 + 2))
        assertFalse(marks.sending("odmain-1", obs, t0 + 3, edit = true), "being removed")
        assertEquals(SendState.Removing(obs, t0 + 2), state())
    }

    @Test
    fun `an edit sends again the marks of its set that are in its feed or held for it`() {
        (1..6).forEach { place("odmain-$it", setId = "set-1") }
        marks.sending("odmain-2", obs, t0, together = 6)
        marks.tick(t0 + MyMarks.SET_TIMEOUT_MS, link = up) // odmain-2: not confirmed
        marks.sending("odmain-1", obs, t0, together = 6)
        marks.confirmAdded("odmain-1", server, "OBS", t0) // in OBS
        marks.sending("odmain-3", obs, t0, together = 6, online = false) // held for OBS
        marks.sending("odmain-5", obs, t0, together = 6) // a first send under way
        marks.sending("odmain-6", recon, t0, together = 6)
        marks.confirmAdded("odmain-6", server, "RECON", t0) // in another feed
        assertEquals(listOf("odmain-1", "odmain-2", "odmain-3"), marks.updates("odmain-1").map { it.uid })
        assertEquals(
            listOf("odmain-1", "odmain-2", "odmain-3", "odmain-5"),
            marks.updates("odmain-5").map { it.uid },
            "its own send goes again",
        )
        assertEquals(listOf("odmain-6"), marks.updates("odmain-6").map { it.uid })
        assertEquals(emptyList(), marks.updates("odmain-4"), "never sent: nothing to update")
        assertEquals(emptyList(), marks.updates("odmain-9"), "not mine")
    }

    @Test
    fun `a set waits longer, and a clock set back times out at once`() {
        place("odmain-1", setId = "set-1")
        place("odmain-2", setId = "set-1")
        place("odmain-3", setId = "set-2")
        assertEquals(MyMarks.SET_TIMEOUT_MS, marks.timeoutMs(marks["odmain-1"]!!))
        assertEquals(MyMarks.TIMEOUT_MS, marks.timeoutMs(marks["odmain-3"]!!), "a set of one")
        assertEquals(2, marks.set("set-1").size)
        marks.sending("odmain-3", obs, t0)
        marks.tick(t0 - 1, link = up)
        assertEquals(SendState.NotConfirmed(obs), state("odmain-3"))
    }

    @Test
    fun `a send of more than five marks at once waits as long as a set`() {
        (1..6).forEach { place("odmain-b$it") }
        (1..6).forEach { assertTrue(marks.sending("odmain-b$it", obs, t0, together = 6)) }
        place("odmain-5")
        marks.sending("odmain-5", obs, t0, together = MyMarks.PACKAGE_ITEMS)
        assertEquals(SendState.Sending(obs, t0, batch = true), state("odmain-b1"))
        assertEquals(MyMarks.SET_TIMEOUT_MS, marks.timeoutMs(marks["odmain-b1"]!!))
        assertEquals(listOf("odmain-5"), marks.tick(t0 + MyMarks.TIMEOUT_MS, link = up), "five fit one send")
        assertEquals(6, marks.tick(t0 + MyMarks.SET_TIMEOUT_MS, link = up).size)
        assertEquals(SendState.NotConfirmed(obs), state("odmain-b6"))
    }

    @Test
    fun `the items placed together and still on the map go as one`() {
        place("odmain-1", setId = "set-1", at = t0)
        place("odmain-2", setId = "set-1", at = t0 + 1)
        place("odmain-3", setId = "set-1", at = t0 + 2)
        place("odmain-4")
        marks.removed("odmain-2", RemovedBy.ME)
        assertEquals(listOf("odmain-1", "odmain-3"), marks.together("odmain-3").map { it.uid })
        assertEquals(listOf("odmain-1", "odmain-3"), marks.together("odmain-2").map { it.uid }, "the rest of its set")
        assertEquals(listOf("odmain-4"), marks.together("odmain-4").map { it.uid })
        marks.removed("odmain-4", RemovedBy.OTHER)
        assertEquals(emptyList(), marks.together("odmain-4"))
        assertEquals(emptyList(), marks.together("nobody"))
    }

    @Test
    fun `a notice confirms only its own feed and server, and moves a mark sent with ATAK's Send`() {
        place()
        marks.sending("odmain-1", obs, t0)
        assertFalse(marks.confirmAdded("odmain-1", server, "RECON", t0))
        assertFalse(marks.confirmAdded("odmain-1", "other:8089:ssl", "OBS", t0), "the same name elsewhere")
        assertFalse(marks.confirmAdded("nobody", server, "OBS", t0))
        place("odmain-2")
        assertFalse(marks.confirmAdded("odmain-2", server, "OBS", t0), "no contact known")
        assertFalse(marks.confirmAdded("odmain-2", server, "OBS", t0, recon), "another feed's contact")
        assertTrue(marks.confirmAdded("odmain-2", server, "OBS", t0, obs))
        assertEquals(SendState.InFeed(obs, t0), state("odmain-2"))
        assertTrue(marks.confirmAdded("odmain-2", server, "OBS", t0 + 9), "a later edit")
        assertEquals(SendState.InFeed(obs, t0 + 9), state("odmain-2"))
    }

    @Test
    fun `Undo in a feed stays removing until TAK's notice, and Put back follows what is known`() {
        place()
        marks.sending("odmain-1", obs, t0)
        marks.confirmAdded("odmain-1", server, "OBS", t0)
        assertTrue(marks.removing("odmain-1", t0 + 1))
        assertFalse(marks.removing("odmain-1", t0 + 2), "already removing")
        assertFalse(marks.removed("odmain-1", RemovedBy.ME), "leaving the map is not leaving the feed")
        assertFalse(marks.confirmAdded("odmain-1", server, "OBS", t0 + 2), "a late add changes nothing")
        val mark = marks["odmain-1"]!!
        assertFalse(marks.removalOverdue(mark, t0 + MyMarks.TIMEOUT_MS))
        assertTrue(marks.removalOverdue(mark, t0 + 1 + MyMarks.TIMEOUT_MS))
        assertTrue(marks.putBack("odmain-1"), "OBS may still have it")
        assertEquals(SendState.InFeed(obs, null), state())
        marks.removing("odmain-1", t0 + 3)
        assertFalse(marks.confirmRemoved("odmain-1", server, "RECON"))
        assertTrue(marks.confirmRemoved("odmain-1", server, "OBS"))
        assertEquals(SendState.Removed(RemovedBy.ME, obs), state())
        assertFalse(marks.removalOverdue(marks["odmain-1"]!!, t0 + 4))
        assertTrue(marks.putBack("odmain-1"), "removed from OBS: back only here")
        assertEquals(SendState.Local, state())
        assertFalse(marks.putBack("odmain-1"))
        assertFalse(marks.removing("odmain-1", t0), "not in a feed")
    }

    @Test
    fun `a mark removed by someone else is kept as such, with no Put back`() {
        place()
        assertTrue(marks.removed("odmain-1", RemovedBy.OTHER))
        assertEquals(SendState.Removed(RemovedBy.OTHER), state())
        assertFalse(marks.removed("odmain-1", RemovedBy.ME), "once")
        assertFalse(marks.putBack("odmain-1"))
        assertFalse(marks.removed("nobody", RemovedBy.OTHER))
    }

    @Test
    fun `role sends come only before a feed, and every phone reached stays within the cap`() {
        place()
        assertTrue(marks.sentToRoles("odmain-1", listOf("HQ"), listOf("ANDROID-1", "ANDROID-2"), t0))
        assertEquals(SendState.Local, state())
        assertTrue(marks.sentToRoles("odmain-1", listOf("Team Lead", "HQ"), listOf("ANDROID-2", "ANDROID-3"), t0 + 1))
        assertEquals(RoleSend(listOf("HQ", "Team Lead"), setOf("ANDROID-1", "ANDROID-2", "ANDROID-3"), t0 + 1), marks["odmain-1"]!!.roles)
        assertFalse(marks.sentToRoles("odmain-1", listOf("HQ"), (4..65).map { "ANDROID-$it" }, t0), "65 phones")
        assertFalse(marks.sentToRoles("odmain-1", listOf("Everyone"), listOf("ANDROID-9"), t0))
        assertFalse(marks.sentToRoles("odmain-1", emptyList(), listOf("ANDROID-9"), t0))
        assertFalse(marks.sentToRoles("odmain-1", listOf("HQ"), emptyList(), t0))
        assertFalse(marks.sentToRoles("odmain-1", listOf("HQ"), listOf("bad uid"), t0))
        marks.sending("odmain-1", obs, t0)
        assertFalse(marks.sentToRoles("odmain-1", listOf("HQ"), listOf("ANDROID-9"), t0), "in a feed now")
        assertEquals(3, marks["odmain-1"]!!.roles!!.uids.size, "the phones are still recorded for Undo")
    }

    @Test
    fun `a role send that never went out is taken back to what was recorded before`() {
        place()
        assertNull(marks["odmain-1"]!!.roles)
        assertTrue(marks.sentToRoles("odmain-1", listOf("HQ"), listOf("ANDROID-1"), t0))
        assertTrue(marks.unsentToRoles("odmain-1", null), "the first send did not go")
        assertNull(marks["odmain-1"]!!.roles)
        assertTrue(marks.sentToRoles("odmain-1", listOf("HQ"), listOf("ANDROID-1"), t0))
        val before = marks["odmain-1"]!!.roles
        assertTrue(marks.sentToRoles("odmain-1", listOf("Team Lead"), listOf("ANDROID-2"), t0 + 1))
        assertTrue(marks.unsentToRoles("odmain-1", before), "a later one did not")
        assertEquals(RoleSend(listOf("HQ"), setOf("ANDROID-1"), t0), marks["odmain-1"]!!.roles)
        assertFalse(marks.unsentToRoles("nobody", null))
        marks.sending("odmain-1", obs, t0)
        assertFalse(marks.unsentToRoles("odmain-1", null), "in a feed now: its phones stay recorded for Undo")
        assertEquals(RoleSend(listOf("HQ"), setOf("ANDROID-1"), t0), marks["odmain-1"]!!.roles)
    }

    @Test
    fun `Put back after a role Undo comes back sent to no role`() {
        place()
        marks.sentToRoles("odmain-1", listOf("HQ"), listOf("ANDROID-1", "ANDROID-2"), t0)
        assertTrue(marks.removed("odmain-1", RemovedBy.ME))
        assertTrue(marks.putBack("odmain-1"))
        assertEquals(SendState.Local, state())
        assertNull(marks["odmain-1"]!!.roles, "its phones were sent a delete")
        place("odmain-2")
        marks.sentToRoles("odmain-2", listOf("HQ"), listOf("ANDROID-1"), t0)
        marks.sending("odmain-2", obs, t0)
        marks.confirmAdded("odmain-2", server, "OBS", t0)
        marks.removing("odmain-2", t0 + 1)
        assertTrue(marks.putBack("odmain-2"), "OBS may still have it")
        assertEquals(SendState.InFeed(obs, null), state("odmain-2"))
        assertNull(marks["odmain-2"]!!.roles)
        assertFalse(marks.putBack("nobody"))
    }

    @Test
    fun `another device's copy ends a mark that never went to a feed, and is a change to one in a feed`() {
        place("odmain-unit-1J")
        place("odmain-h")
        sent("odmain-h")
        place("odmain-r")
        marks.sentToRoles("odmain-r", listOf("HQ"), listOf("ANDROID-1"), t0)
        listOf("odmain-unit-1J", "odmain-h", "odmain-r").forEach {
            assertTrue(marks.replaced(it), it)
            assertFalse(it in marks, it)
        }
        place("odmain-f")
        marks.sending("odmain-f", obs, t0)
        assertFalse(marks.replaced("odmain-f"), "sending")
        marks.tick(t0 + MyMarks.TIMEOUT_MS, link = up)
        assertFalse(marks.replaced("odmain-f"), "not confirmed: it may be in OBS")
        marks.confirmAdded("odmain-f", server, "OBS", t0)
        assertFalse(marks.replaced("odmain-f"), "the feed owner's change")
        place("odmain-x")
        marks.removed("odmain-x", RemovedBy.ME)
        assertFalse(marks.replaced("odmain-x"))
        assertFalse(marks.replaced("nobody"))
    }

    @Test
    fun `a hand-off is recorded before a feed, and leaves a feed send as it is`() {
        place()
        assertTrue(sent())
        assertEquals(SendState.Handed("fi.example.fires"), state())
        assertTrue(sent(provider = "fi.example.drone"))
        assertEquals(SendState.Handed("fi.example.drone"), state(), "the latest provider")
        assertFalse(sent(provider = "Fires"), "not a provider id")
        assertFalse(sent("nobody"))
        marks.sending("odmain-1", obs, t0)
        assertTrue(sent())
        assertEquals(SendState.Sending(obs, t0), state())
        marks.removed("odmain-1", RemovedBy.OTHER)
        assertFalse(sent())
    }

    @Test
    fun `a Send to row's sent shares a mark only here, and leaves one handed on or in a feed as it is`() {
        place()
        assertTrue(sent(provider = "fi.opendefence.atak.matrix", send = true))
        assertEquals(SendState.Shared("fi.opendefence.atak.matrix"), state())
        assertEquals(LabelStatus.Shared("fi.opendefence.atak.matrix"), marks["odmain-1"]?.labelStatus)
        assertTrue(marks["odmain-1"]!!.canSendTo(obs), "still free for a feed")
        sent()
        assertTrue(sent(provider = "fi.opendefence.atak.matrix", send = true))
        assertEquals(SendState.Handed("fi.example.fires"), state(), "handed to Fires, never to ODMatrix")
        marks.sending("odmain-1", obs, t0)
        assertTrue(sent(provider = "fi.opendefence.atak.matrix", send = true))
        assertEquals(SendState.Sending(obs, t0), state())
    }

    @Test
    fun `placing a mark again keeps where it went, and records the spot before`() {
        place()
        marks.sending("odmain-1", obs, t0)
        marks.confirmAdded("odmain-1", server, "OBS", t0)
        val spot = Point(60.0, 25.0)
        val moved = marks.place("odmain-1", null, MarkKind.POINT, Identity.FRIEND, t0 + 1, spot)
        assertEquals(SendState.Changed(obs), moved.state)
        assertEquals(spot, moved.previous)
        assertTrue(marks.sending("odmain-1", obs, t0 + 2), "sent as an update")
        place("odmain-2")
        marks.sentToRoles("odmain-2", listOf("HQ"), listOf("ANDROID-1"), t0)
        assertEquals(1, place("odmain-2").roles!!.uids.size, "still on those phones")
        marks.removed("odmain-2", RemovedBy.OTHER)
        assertNull(place("odmain-2").roles, "placed anew")
        assertEquals(listOf("odmain-1", "odmain-2"), marks.all.map { it.uid })
    }

    @Test
    fun `a mark taken off my map only never says its feed lost it`() {
        place()
        marks.sending("odmain-1", obs, t0)
        marks.confirmAdded("odmain-1", server, "OBS", t0)
        assertTrue(marks.removedHere("odmain-1"))
        assertEquals(SendState.Removed(RemovedBy.ME), state())
        assertFalse(marks.removedHere("odmain-1"), "removed already")
        place("odmain-2")
        marks.sending("odmain-2", obs, t0)
        marks.removing("odmain-2", t0)
        assertFalse(marks.removedHere("odmain-2"), "a removal asked waits for TAK's notice")
        assertFalse(marks.removedHere("nobody"))
    }

    @Test
    fun `Move back drops the spot before, and a move kept here leaves the mark in its feed again`() {
        val spot = Point(60.0, 25.0)
        place()
        marks.sending("odmain-1", obs, t0)
        marks.confirmAdded("odmain-1", server, "OBS", t0)
        marks.place("odmain-1", null, MarkKind.POINT, Identity.FRIEND, t0 + 1, spot)
        assertTrue(marks.movedBack("odmain-1"))
        assertEquals(SendState.InFeed(obs, null), state(), "the feed has that spot, unconfirmed")
        assertNull(marks["odmain-1"]?.previous)
        assertFalse(marks.movedBack("odmain-1"), "no spot before now")
        marks.place("odmain-2", null, MarkKind.POINT, Identity.FRIEND, t0, spot)
        assertTrue(marks.movedBack("odmain-2"))
        assertEquals(SendState.Local, state("odmain-2"), "only here, as before")
        assertFalse(marks.movedBack("nobody"))
    }

    @Test
    fun `a held first send moved back is local again`() {
        val spot = Point(60.0, 25.0)
        marks.place("odmain-1", null, MarkKind.POINT, Identity.FRIEND, t0, spot)
        assertTrue(marks.sending("odmain-1", obs, t0, online = false))
        assertEquals(SendState.Queued(obs), state())
        assertTrue(marks.movedBack("odmain-1"))
        assertEquals(SendState.Local, state(), "the feed never had it")
        assertNull(marks["odmain-1"]?.previous)
        assertTrue(marks.queued().isEmpty(), "nothing is held for the feed any more")
    }

    @Test
    fun `a held update moved back stays held`() {
        place()
        marks.sending("odmain-1", obs, t0)
        marks.confirmAdded("odmain-1", server, "OBS", t0)
        marks.sending("odmain-1", obs, t0 + 1, online = false)
        marks.place("odmain-1", null, MarkKind.POINT, Identity.FRIEND, t0 + 2, Point(60.0, 25.0))
        assertEquals(SendState.Queued(obs, Held.UPDATE), state())
        assertTrue(marks.movedBack("odmain-1"))
        assertEquals(SendState.Queued(obs, Held.UPDATE), state(), "its feed has an older version")
    }

    @Test
    fun `a held first send removed was in no feed`() {
        place()
        marks.sending("odmain-1", obs, t0, online = false)
        assertTrue(marks.removed("odmain-1", RemovedBy.ME))
        assertEquals(SendState.Removed(RemovedBy.ME), state())
        place("odmain-2")
        marks.sending("odmain-2", obs, t0, online = false)
        marks.sending("odmain-2", obs, t0 + 1)
        assertTrue(marks.removed("odmain-2", RemovedBy.ME))
        assertEquals(SendState.Removed(RemovedBy.ME, obs), state("odmain-2"), "a send under way may have reached it")
    }

    @Test
    fun `a held send handed to Data Sync before may be in its feed`() {
        place("odmain-1")
        marks.sending("odmain-1", obs, t0)
        marks.tick(t0 + 1, link = null)
        assertEquals(SendState.Queued(obs, Held.AGAIN), state("odmain-1"), "the server went before TAK's notice")
        place("odmain-2")
        marks.sending("odmain-2", obs, t0)
        marks.tick(t0 + MyMarks.TIMEOUT_MS, link = up)
        assertTrue(marks.sending("odmain-2", obs, t0 + MyMarks.TIMEOUT_MS + 1, online = false), "Try again, offline")
        assertEquals(SendState.Queued(obs, Held.AGAIN), state("odmain-2"))
        place("odmain-3")
        marks.sending("odmain-3", obs, t0, online = false)
        assertTrue(marks.sending("odmain-3", obs, t0 + 1, online = false))
        assertEquals(SendState.Queued(obs), state("odmain-3"), "held twice, never handed over")
        assertTrue(marks.sending("odmain-2", obs, t0 + 2, online = false))
        assertEquals(SendState.Queued(obs, Held.AGAIN), state("odmain-2"), "held twice, once handed over")
        assertEquals(listOf(false, false, true), listOf("odmain-1", "odmain-2", "odmain-3").map { marks[it]!!.heldFirst })
        assertTrue(marks.unheld("odmain-1"))
        assertEquals(SendState.NotConfirmed(obs), state("odmain-1"))
    }

    @Test
    fun `a held send handed to Data Sync before is removed from its feed, and a move back keeps it held`() {
        place()
        marks.sending("odmain-1", obs, t0)
        marks.tick(t0 + 1, link = null)
        assertTrue(marks.removed("odmain-1", RemovedBy.ME))
        assertEquals(SendState.Removed(RemovedBy.ME, obs), state(), "a send held after it went may have reached it")
        place("odmain-2")
        marks.sending("odmain-2", obs, t0)
        marks.tick(t0 + 1, link = null)
        marks.place("odmain-2", null, MarkKind.POINT, Identity.FRIEND, t0 + 2, Point(60.0, 25.0))
        assertTrue(marks.movedBack("odmain-2"))
        assertEquals(SendState.Queued(obs, Held.AGAIN), state("odmain-2"), "the feed may have it, so the send stays")
        assertTrue(marks.removing("odmain-2", t0 + 3))
        assertEquals(SendState.Removing(obs, t0 + 3), state("odmain-2"))
    }

    @Test
    fun `over the cap, removed marks go first, then settled ones, each oldest first`() {
        val small = MyMarks(cap = 3)
        small.place("odmain-1", null, MarkKind.POINT, Identity.HOSTILE, t0)
        small.place("odmain-2", null, MarkKind.POINT, Identity.HOSTILE, t0 + 1)
        small.place("odmain-3", null, MarkKind.POINT, Identity.HOSTILE, t0 + 2)
        small.sending("odmain-1", obs, t0)
        small.confirmAdded("odmain-1", server, "OBS", t0)
        small.removed("odmain-3", RemovedBy.OTHER)
        small.place("odmain-4", null, MarkKind.POINT, Identity.HOSTILE, t0 + 3)
        assertEquals(listOf("odmain-1", "odmain-2", "odmain-4"), small.all.map { it.uid })
        small.place("odmain-5", null, MarkKind.POINT, Identity.HOSTILE, t0 + 4)
        assertEquals(listOf("odmain-2", "odmain-4", "odmain-5"), small.all.map { it.uid })
        small.place("odmain-6", null, MarkKind.POINT, Identity.HOSTILE, t0 + 5)
        assertEquals(listOf("odmain-4", "odmain-5", "odmain-6"), small.all.map { it.uid })
    }
}
