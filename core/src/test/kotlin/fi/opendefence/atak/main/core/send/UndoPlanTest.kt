package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UndoPlanTest {
    private val obs = Feed("tak-8443-ssl-OBS", "OBS")
    private val recon = Feed("tak-8443-ssl-RECON", "RECON")
    private val hq = RoleSend(listOf("HQ"), setOf("ANDROID-1", "ANDROID-2"), 5)
    private val medics = RoleSend(listOf("HQ", "Medic"), setOf("ANDROID-2", "ANDROID-3"), 6)
    private val before = Point(60.17, 24.94)

    private fun mark(
        state: SendState = SendState.Local,
        uid: String = "odmain-1",
        roles: RoleSend? = null,
        previous: Point? = null,
    ) = MyMark(uid, null, MarkKind.POINT, Identity.FRIEND, 0, state, roles, previous)

    private fun of(
        vararg marks: MyMark,
        writable: Set<Feed> = setOf(obs, recon),
        asks: Boolean = true,
    ) = UndoPlan.of(marks.toList(), writable, asks)

    @Test
    fun `a unit placed again and not in a feed moves back here`() {
        assertEquals(UndoPlan.MoveBack(before), of(mark(previous = before)))
        assertEquals(UndoPlan.MoveBack(before), of(mark(SendState.Changed(obs), previous = before)), "the feed has the old spot already")
        assertEquals(
            UndoPlan.MoveBack(before),
            of(mark(SendState.Changed(obs), previous = before), writable = emptySet()),
            "even when locked",
        )
        assertEquals(UndoPlan.MoveBack(before), of(mark(previous = before, roles = hq)), "a role send does not stop it")
    }

    @Test
    fun `a unit whose move went to its feed moves back there after one confirmation`() {
        assertEquals(UndoPlan.MoveBackInFeed(before, obs), of(mark(SendState.InFeed(obs, 9), previous = before)))
        assertEquals(UndoPlan.MoveBackInFeed(before, obs), of(mark(SendState.NotConfirmed(obs), previous = before)))
    }

    @Test
    fun `a feed that no longer takes my changes keeps the move and says so`() {
        assertEquals(UndoPlan.Locked(obs), of(mark(SendState.InFeed(obs, 9), previous = before), writable = setOf(recon)))
        assertEquals(UndoPlan.Locked(obs), of(mark(SendState.NotConfirmed(obs), previous = before), writable = emptySet()))
    }

    @Test
    fun `a move still on its way, or none, removes the mark instead`() {
        val sending = of(mark(SendState.Sending(obs, 1), previous = before))
        assertEquals(UndoPlan.Confirm(listOf("OBS"), emptyList(), 0), sending)
        assertEquals(UndoPlan.MoveBack(before), of(mark(SendState.Queued(obs), previous = before)), "held before its first send")
        assertEquals(
            UndoPlan.Confirm(listOf("OBS"), emptyList(), 0),
            of(mark(SendState.Queued(obs, Held.UPDATE), previous = before)),
            "a held update",
        )
        assertEquals(UndoPlan.Confirm(listOf("OBS"), emptyList(), 0), of(mark(SendState.InFeed(obs, 9))), "no spot before")
        assertEquals(
            UndoPlan.TakeOff,
            of(mark(SendState.Handed("fi.example.fires"), previous = before)),
            "handed, not placed again in a feed",
        )
    }

    @Test
    fun `a mark that never left this phone goes at once`() {
        assertEquals(UndoPlan.TakeOff, of(mark()))
        assertEquals(UndoPlan.TakeOff, of(mark(SendState.Handed("fi.example.fires"))))
        assertEquals(UndoPlan.TakeOff, of(mark(), asks = false), "Data Sync's prompt does not matter without a feed")
        assertEquals(UndoPlan.TakeOff, of(mark(uid = "odmain-1"), mark(uid = "odmain-2")))
        assertEquals(UndoPlan.TakeOff, of(), "nothing to remove")
    }

    @Test
    fun `a set never moves back, each of its marks goes`() {
        assertEquals(UndoPlan.TakeOff, of(mark(uid = "odmain-1", previous = before), mark(uid = "odmain-2", previous = before)))
        val inFeed = of(mark(SendState.InFeed(obs, 9), uid = "odmain-1", previous = before), mark(SendState.Local, uid = "odmain-2"))
        assertEquals(UndoPlan.Confirm(listOf("OBS"), emptyList(), 0), inFeed)
    }

    @Test
    fun `a mark in a feed that is no longer writable is locked, before anything else`() {
        val inObs = mark(SendState.InFeed(obs, 9))
        assertEquals(UndoPlan.Locked(obs), of(inObs, writable = emptySet()))
        assertEquals(UndoPlan.Locked(obs), of(inObs, writable = setOf(recon), asks = false), "never removes would say less")
        val mixed = of(mark(SendState.InFeed(recon, 9), uid = "odmain-1"), inObs, writable = setOf(recon))
        assertEquals(UndoPlan.Locked(obs), mixed, "one locked mark locks the set")
        assertEquals(UndoPlan.Locked(obs), of(mark(SendState.Local), inObs, writable = emptySet()))
    }

    @Test
    fun `with Data Sync set never to remove, the feeds keep the marks`() {
        val inObs = mark(SendState.InFeed(obs, 9), uid = "odmain-1")
        val inRecon = mark(SendState.Sending(recon, 9), uid = "odmain-2")
        val alsoObs = mark(SendState.NotConfirmed(obs), uid = "odmain-3")
        assertEquals(UndoPlan.NeverRemoves(listOf("OBS")), of(inObs, asks = false))
        assertEquals(UndoPlan.NeverRemoves(listOf("OBS", "RECON")), of(inObs, inRecon, alsoObs, asks = false), "each name once")
        assertEquals(UndoPlan.NeverRemoves(listOf("OBS")), of(inObs, mark(uid = "odmain-4"), asks = false), "a mark never sent rides along")
        assertEquals(UndoPlan.Confirm(listOf("OBS"), emptyList(), 0), of(inObs, asks = true))
    }

    @Test
    fun `phones of a role send alone ask for confirmation, whatever Data Sync does`() {
        val handed = mark(SendState.Handed("fi.example.fires"), roles = hq)
        assertEquals(UndoPlan.Confirm(emptyList(), listOf("HQ"), 2), of(handed))
        assertEquals(UndoPlan.Confirm(emptyList(), listOf("HQ"), 2), of(handed, asks = false))
    }

    @Test
    fun `the confirmation names feeds, roles and phones once each`() {
        val first = mark(SendState.Queued(obs), uid = "odmain-1", roles = hq)
        val second = mark(SendState.InFeed(obs, 9), uid = "odmain-2", roles = medics)
        val third = mark(SendState.Local, uid = "odmain-3", roles = medics)
        assertEquals(UndoPlan.Confirm(listOf("OBS"), listOf("HQ", "Medic"), 3), of(first, second, third))
        assertEquals(UndoPlan.Confirm(listOf("OBS"), listOf("HQ", "Medic"), 3), of(second, mark(uid = "odmain-4", roles = hq)))
        assertEquals(UndoPlan.Confirm(listOf("OBS"), listOf("HQ", "Medic"), 2), of(second, third), "ANDROID-2 and 3, once each")
    }

    @Test
    fun `a mark held before its first send goes at once, as one never sent`() {
        assertEquals(UndoPlan.TakeOff, of(mark(SendState.Queued(obs))))
        assertEquals(UndoPlan.TakeOff, of(mark(SendState.Queued(obs)), writable = emptySet()), "nothing to lock")
        assertEquals(UndoPlan.TakeOff, of(mark(SendState.Queued(obs)), asks = false), "Data Sync's prompt does not matter")
        assertEquals(UndoPlan.Confirm(emptyList(), listOf("HQ"), 2), of(mark(SendState.Queued(obs), roles = hq)))
        assertEquals(UndoPlan.Confirm(listOf("OBS"), emptyList(), 0), of(mark(SendState.Queued(obs, Held.UPDATE))), "a held update")
        assertEquals(
            UndoPlan.Confirm(listOf("OBS"), emptyList(), 0),
            of(mark(SendState.Queued(obs, Held.AGAIN))),
            "handed to Data Sync before, so the feed may have it",
        )
        assertEquals(
            UndoPlan.Confirm(listOf("OBS"), emptyList(), 0),
            of(mark(SendState.Queued(obs, Held.AGAIN), previous = before)),
            "a move back does not hide it",
        )
        val set = of(mark(SendState.Queued(obs), uid = "odmain-1"), mark(SendState.InFeed(obs, 9), uid = "odmain-2"))
        assertEquals(UndoPlan.Confirm(listOf("OBS"), emptyList(), 0), set)
    }

    @Test
    fun `a send held again after the server went, or on Try again, asks to be removed`() {
        val marks = MyMarks()
        marks.place("odmain-1", null, MarkKind.POINT, Identity.FRIEND, 0)
        marks.sending("odmain-1", obs, 1)
        marks.tick(2, link = null)
        val lost = UndoPlan.of(listOf(marks["odmain-1"]!!), setOf(obs), true)
        assertEquals(UndoPlan.Confirm(listOf("OBS"), emptyList(), 0), lost, "the server went before TAK's notice")
        assertEquals(UndoPlan.Locked(obs), UndoPlan.of(listOf(marks["odmain-1"]!!), emptySet(), true), "and it can be locked")
        assertEquals(UndoPlan.NeverRemoves(listOf("OBS")), UndoPlan.of(listOf(marks["odmain-1"]!!), setOf(obs), false))
        marks.place("odmain-2", null, MarkKind.POINT, Identity.FRIEND, 0)
        marks.sending("odmain-2", obs, 1)
        marks.tick(1 + MyMarks.TIMEOUT_MS, link = Link(now = 0, since = 0))
        marks.sending("odmain-2", obs, 2 + MyMarks.TIMEOUT_MS, online = false)
        val again = UndoPlan.of(listOf(marks["odmain-2"]!!), setOf(obs), true)
        assertEquals(UndoPlan.Confirm(listOf("OBS"), emptyList(), 0), again, "Try again, offline")
    }

    @Test
    fun `a mark whose removal was asked already is not locked, and counts with its feed`() {
        val removing = mark(SendState.Removing(obs, 5), roles = hq)
        assertEquals(UndoPlan.Confirm(listOf("OBS"), listOf("HQ"), 2), of(removing, writable = emptySet()))
    }

    @Test
    fun `the old spot goes to the feed only while its mark is still there and writable`() {
        assertEquals(obs, UndoPlan.moveBackFeed(mark(SendState.InFeed(obs, 9)), setOf(obs)))
        assertEquals(obs, UndoPlan.moveBackFeed(mark(SendState.NotConfirmed(obs)), setOf(obs, recon)))
        assertNull(UndoPlan.moveBackFeed(mark(SendState.InFeed(obs, 9)), setOf(recon)), "locked since the sheet opened")
        assertNull(UndoPlan.moveBackFeed(mark(SendState.InFeed(obs, 9)), emptySet()))
        assertNull(UndoPlan.moveBackFeed(mark(SendState.Local), setOf(obs)), "in no feed")
        assertNull(UndoPlan.moveBackFeed(mark(SendState.Removed(RemovedBy.ME)), setOf(obs)), "removed meanwhile")
        assertNull(UndoPlan.moveBackFeed(mark(SendState.Removing(obs, 5)), setOf(obs)), "being removed")
    }

    @Test
    fun `a forced delete goes only to the phones a role send reached`() {
        val one = mark(SendState.Local, uid = "odmain-1", roles = hq)
        val none = mark(SendState.InFeed(obs, 9), uid = "odmain-2")
        val two = mark(SendState.Local, uid = "odmain-3", roles = medics)
        assertEquals(
            listOf(ForceDelete("odmain-1", listOf("ANDROID-1", "ANDROID-2")), ForceDelete("odmain-3", listOf("ANDROID-2", "ANDROID-3"))),
            UndoPlan.deletes(listOf(one, none, two)),
        )
        assertTrue(UndoPlan.deletes(listOf(none)).isEmpty(), "a mark in a feed only: Data Sync's prompt removes it")
        assertTrue(UndoPlan.deletes(emptyList()).isEmpty())
    }
}
