package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.relevance.Freshness
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A fake map and clock for the Inbox: Helsinki, a fix, a 2 km radius and a day's lifetime. */
open class InboxFixture {
    val minute = 60_000L
    val hour = 60 * minute
    var now = 1_800_000_000_000L
    var me: Fix? = Fix(HOME.lat, HOME.lon)
    var area: UnitArea? = null
    var radius = 2_000
    var inbox = Inbox()

    fun at() = Situation(me, area, now, radius)

    fun enemy(
        uid: String = "u1",
        north: Double = 420.0,
        east: Double = 0.0,
        time: Long = now,
        identity: Identity? = Identity.HOSTILE,
        status: Status = Status.PRESENT,
        count: Int? = null,
        echelon: Echelon? = null,
        activity: Activity? = null,
        mine: Boolean = false,
    ) = Sighting(
        uid,
        identity,
        null,
        "a-h-G",
        listOf(HOME.at(east, north)),
        observedAt = time,
        receivedAt = now,
        status = status,
        count = count,
        echelon = echelon,
        activity = activity,
        mine = mine,
    )

    fun observe(s: Sighting) = inbox.observe(s, at())

    fun report(uid: String = "u1") = inbox.reports().single { it.key == uid }

    fun keys(section: Section) = inbox.rows()[section].orEmpty().map { it.key }
}

class InboxTest : InboxFixture() {
    @Test
    fun `a close enemy is raised, unread, on the badge and alerts`() {
        assertEquals(Change.RAISED, observe(enemy()))
        assertEquals(listOf("u1"), keys(Section.CLOSE))
        assertEquals(1, inbox.badged().size)
        assertEquals(Level.CLOSE, inbox.alert("u1", Change.RAISED))
        assertEquals(Level.CLOSE, inbox.alert("u1", Change.RAISED, caughtUp = true), "close, even caught up after offline time")
        assertEquals(1, inbox.unreadClose())
        val r = report()
        assertTrue(r.unread && r.band == Band.CLOSE && r.standing == Standing.LIVE && r.freshness == Freshness.FRESH)
        assertNear(420.0, r.distance, 3.0)
        assertEquals(0, r.bearing)
        assertNull(r.moved)
    }

    @Test
    fun `near offers a near alert, and beyond it is held for the picture only`() {
        assertEquals(Change.RAISED, observe(enemy("near", north = 1_500.0)))
        assertEquals(Level.NEAR, inbox.alert("near", Change.RAISED))
        assertNull(inbox.alert("near", Change.RAISED, caughtUp = true), "caught up after offline time: close only")
        assertNull(inbox.alert("near", Change.SILENT))
        assertNull(inbox.alert("near", Change.ESCALATED), "only a new one is news")
        assertEquals(Change.SILENT, observe(enemy("far", north = 3_000.0)))
        assertEquals(
            listOf("near"),
            inbox
                .rows()
                .values
                .flatten()
                .map { it.key },
        )
        assertEquals(1, inbox.badged().size)
        assertNull(inbox.alert("far", Change.RAISED), "outside every band")
        assertTrue(report("far").unread && report("far").band == Band.OUT, "new for the picture")
        assertTrue(inbox.has("far") && !inbox.has("nothing"))
    }

    @Test
    fun `my unit's area counts on the badge`() {
        area = UnitArea(listOf(square(5_000.0, 5_000.0, 2_000.0)), emptyList())
        assertEquals(Change.RAISED, observe(enemy(north = 6_000.0, east = 6_000.0)))
        assertEquals(listOf("u1"), keys(Section.AREA))
        assertEquals(1, inbox.badged().size)
        assertEquals(Level.NEAR, inbox.alert("u1", Change.RAISED), "in my unit's area")
    }

    @Test
    fun `the same copy again is ignored, even received later`() {
        val s = enemy()
        observe(s)
        assertEquals(Change.IGNORED, observe(s))
        assertEquals(Change.IGNORED, observe(s.copy(receivedAt = now + minute)))
    }

    @Test
    fun `a move over 50 m is unread again, from its last change, and says how far`() {
        observe(enemy(north = 1_200.0))
        inbox.markRead(listOf("u1"))
        assertEquals(Change.SILENT, observe(enemy(north = 1_240.0)), "40 m")
        assertFalse(report().unread)
        assertNull(report().moved, "under 50 m is jitter")
        assertEquals(Change.RESEEN, observe(enemy(north = 1_270.0)), "70 m, at the same time")
        assertTrue(report().unread)
        assertNear(70.0, report().moved, 3.0)
        inbox.markRead(listOf("u1"))
        assertEquals(Change.SILENT, observe(enemy(north = 1_310.0)))
        assertEquals(Change.RESEEN, observe(enemy(north = 1_330.0)), "slow drift counts")
    }

    @Test
    fun `each material change makes it unread and puts it on top`() {
        val start = now
        val changes =
            listOf(
                enemy(identity = Identity.UNKNOWN, north = 300.0) to Change.ESCALATED, // into a closer band
                enemy(identity = Identity.HOSTILE, north = 1_000.0) to Change.ESCALATED, // unknown turns hostile
                enemy(identity = Identity.UNKNOWN, north = 1_000.0, activity = Activity.FIRING) to Change.ESCALATED,
                enemy(identity = Identity.UNKNOWN, north = 1_000.0, count = 3) to Change.ESCALATED,
                enemy(identity = Identity.UNKNOWN, north = 1_000.0, echelon = Echelon.PLATOON) to Change.ESCALATED,
                enemy(identity = Identity.UNKNOWN, north = 1_100.0) to Change.RESEEN, // moved 100 m
                enemy(identity = Identity.UNKNOWN, north = 1_000.0).copy(sidc = "10061000001211000000") to Change.RESEEN,
            )
        for ((change, expected) in changes) {
            now = start
            inbox = Inbox()
            observe(enemy(identity = Identity.UNKNOWN, north = 1_000.0))
            observe(enemy("other", north = 1_100.0, identity = Identity.UNKNOWN))
            inbox.markRead(listOf("u1"))
            now = start + 2 * minute
            assertEquals(expected, observe(change.copy(receivedAt = now)), "$change")
            assertTrue(report().unread)
            assertEquals(
                "u1",
                inbox
                    .rows()
                    .values
                    .flatten()
                    .first()
                    .key,
                "on top",
            )
        }
    }

    @Test
    fun `what is no material change stays read, whatever its time`() {
        observe(enemy(north = 1_000.0, count = 3, activity = Activity.FIRING))
        inbox.markRead(listOf("u1"))
        now += 10 * minute
        listOf(
            enemy(north = 1_000.0, count = 3, activity = Activity.FIRING),
            enemy(north = 1_000.0, count = 3, activity = Activity.MOVING),
            enemy(north = 1_040.0, count = 3, activity = Activity.MOVING).copy(title = "renamed"),
        ).forEach { assertEquals(Change.SILENT, observe(it), "$it") }
        assertFalse(report().unread)
        assertEquals(Change.RESEEN, observe(enemy(north = 1_040.0, count = 2)), "fewer")
        inbox.markRead(listOf("u1"))
        assertEquals(Change.RESEEN, observe(enemy(north = 2_300.0, count = 2)), "moved, inside near's margin")
        assertEquals(Band.NEAR, report().band)
    }

    @Test
    fun `newest first by the last material change, and close always on top`() {
        observe(enemy("old-close", north = 400.0, time = now - 30 * minute))
        observe(enemy("near-1", north = 1_000.0, time = now - 20 * minute))
        observe(enemy("near-2", north = 1_200.0, time = now - 10 * minute))
        assertEquals(listOf(Section.CLOSE, Section.NEAR), inbox.rows().keys.toList())
        assertEquals(listOf("near-2", "near-1"), keys(Section.NEAR))
        assertEquals(listOf("old-close", "near-2", "near-1"), inbox.unread().map { it.key })
        assertEquals(listOf("near-2", "near-1", "old-close"), inbox.reports().map { it.key })
    }

    @Test
    fun `a clock ahead on the sender counts as now, and stale on arrival goes only to Older`() {
        observe(enemy("future", time = now + 5 * hour))
        assertEquals(now, report("future").time)
        assertEquals(Change.SILENT, observe(enemy("stale", north = 1_000.0, time = now - 25 * hour)))
        assertEquals(listOf("stale"), keys(Section.OLDER))
        assertFalse(report("stale").unread)
        assertEquals(1, inbox.badged().size)
        assertEquals(Change.RESEEN, observe(enemy("stale", north = 1_000.0)), "a fresh copy of what was never read")
        assertTrue(report("stale").unread)
        assertTrue("stale" in inbox.badged())
    }

    @Test
    fun `every row listed counts in listed, Older's too, and the rows outside Older are listedOutsideOlder`() {
        observe(enemy("close"))
        observe(enemy("stale", north = 1_000.0, time = now - 25 * hour))
        observe(enemy("out", north = 9_000.0))
        inbox.post(Post("fi.example.atak", "need", PostKind.NEEDS, "Tehtävä", ttlMs = hour), now)
        assertEquals(setOf("close", "stale", "fi.example.atak:need"), inbox.listed(), "a report outside every band is no row")
        assertEquals(setOf("close", "fi.example.atak:need"), inbox.listedOutsideOlder())
    }

    @Test
    fun `the stale reports are the live ones, read or not, listed in Older or, far off, nowhere`() {
        observe(enemy("stale", north = 1_000.0, time = now - 25 * hour))
        observe(enemy("late", north = 1_000.0))
        observe(enemy("read", north = 1_200.0))
        observe(enemy("far", north = 9_000.0, time = now - 25 * hour))
        inbox.markRead(listOf("read"))
        assertEquals(setOf("stale", "far"), inbox.staleReports(), "beyond every band too, where no row lists it")
        assertTrue("stale" in inbox.listed() && "far" !in inbox.listed(), "Older lists the one, no row lists the far one")
        inbox.markRead(listOf("stale"))
        assertEquals(setOf("stale", "far"), inbox.staleReports(), "read by a tap too")
        now += 25 * hour
        inbox.tick(at())
        assertEquals(setOf("stale", "late", "read", "far"), inbox.staleReports(), "one that went stale, unread or read")
    }

    @Test
    fun `a stale report a fresh copy brings back is stale no more, nor is a removed one held stale`() {
        observe(enemy("stale", north = 1_000.0, time = now - 25 * hour))
        observe(enemy("gone", north = 1_000.0, time = now - 25 * hour))
        inbox.remove("gone", now)
        assertEquals(setOf("stale"), inbox.staleReports())
        assertEquals(Change.RESEEN, observe(enemy("stale", north = 1_000.0)))
        assertEquals(emptySet(), inbox.staleReports())
    }

    @Test
    fun `a read report gone stale stays read when a fresh copy comes`() {
        observe(enemy(north = 1_000.0))
        inbox.markRead(listOf("u1"))
        now += 25 * hour
        inbox.tick(at())
        assertEquals(Freshness.STALE, report().freshness)
        assertEquals(Change.SILENT, observe(enemy(north = 1_000.0)))
        assertFalse(report().unread)
    }

    @Test
    fun `turned friendly, neutral or unknowable leaves the badge but stays in place`() {
        listOf(Identity.FRIEND, Identity.NEUTRAL, null).forEach { identity ->
            inbox = Inbox()
            observe(enemy())
            assertEquals(Change.TURNED, observe(enemy(identity = identity)))
            assertEquals(0, inbox.badged().size)
            assertEquals(Standing.TURNED, report().standing)
            assertEquals(now, report().goneAt)
            assertEquals(listOf("u1"), keys(Section.CLOSE))
            assertEquals(Change.IGNORED, observe(enemy(identity = identity, north = 10.0)), "turned once")
        }
        assertEquals(Change.IGNORED, observe(enemy("friend", identity = Identity.FRIEND)))
        assertEquals(Change.RAISED, observe(enemy(north = 300.0)), "an enemy again")
    }

    @Test
    fun `anticipated never counts, and destroyed is read and never alerts`() {
        assertEquals(Change.IGNORED, observe(enemy(status = Status.ANTICIPATED)))
        observe(enemy())
        assertEquals(Change.SILENT, observe(enemy(status = Status.ANTICIPATED)))
        assertFalse(inbox.has("u1"))
        assertEquals(Change.SILENT, observe(enemy("d", status = Status.DESTROYED)))
        assertFalse(report("d").unread)
        assertEquals(listOf("d"), keys(Section.CLOSE))
        observe(enemy("e"))
        assertEquals(Change.SILENT, observe(enemy("e", status = Status.DESTROYED, count = 5, time = now + 9 * minute)))
        assertFalse(report("e").unread)
        assertEquals(0, inbox.badged().size)
        assertNull(inbox.alert("e", Change.ESCALATED))
    }

    @Test
    fun `my own marks never raise, and my edit of another's report reads it`() {
        assertEquals(Change.SILENT, observe(enemy(mine = true)), "for the picture alone")
        assertFalse(inbox.has("u1"))
        assertNull(inbox.alert("u1", Change.SILENT))
        observe(enemy())
        assertEquals(Change.SILENT, observe(enemy(north = 100.0, mine = true)))
        assertFalse(report().unread)
        now += 3 * minute
        assertEquals(Change.SILENT, observe(enemy(north = 100.0)), "someone else's copy of what I hold")
        assertEquals(Change.RESEEN, observe(enemy(north = 200.0)), "someone else's move")
    }

    @Test
    fun `a held report an authored copy updates still escalates, as its import does`() {
        val own = OwnSends(SentSet(), MadeSet())
        val close = enemy(north = 300.0)

        fun copy(
            s: Sighting,
            imported: Boolean,
        ) = observe(s.copy(mine = own.origin(s.uid, 0, imported, inbox.has(s.uid), authored = true) == Origin.MINE))
        assertEquals(Change.RAISED, observe(enemy(north = 1_500.0)))
        inbox.markRead(listOf("u1"))
        assertEquals(Change.ESCALATED, copy(close, imported = false), "ATAK's refresh while it imports a sender's copy")
        assertTrue(report().unread)
        assertEquals(Level.CLOSE, inbox.alert("u1", Change.ESCALATED))
        assertEquals(Change.IGNORED, copy(close, imported = true), "the import of the same copy")
        assertTrue(report().unread)
    }

    @Test
    fun `a removed report an authored copy brings back is not revived read`() {
        val own = OwnSends(SentSet(), MadeSet())
        observe(enemy(north = 300.0))
        inbox.removeUnseen(emptySet(), now)
        assertEquals(Standing.REMOVED, report().standing)
        now += minute
        val back = enemy(north = 600.0).copy(mine = own.origin("u1", 0, false, inbox.has("u1"), authored = true) == Origin.MINE)
        assertFalse(back.mine)
        assertEquals(Change.RAISED, observe(back))
        assertEquals(Standing.LIVE, report().standing)
        assertTrue(report().unread)
    }

    @Test
    fun `a report only I made is the picture's alone, read, until it goes or someone else's copy comes`() {
        assertEquals(Change.SILENT, observe(enemy("mine", mine = true)))
        assertEquals(Change.IGNORED, observe(enemy("mine", mine = true)), "the same again")
        assertTrue(inbox.owns("mine"))
        assertFalse(inbox.has("mine"))
        assertTrue(inbox.rows().isEmpty() && inbox.badged().isEmpty() && inbox.unread().isEmpty() && inbox.listed().isEmpty())
        val own = inbox.own().single()
        assertFalse(own.unread)
        assertEquals(own, inbox.find("mine"))
        observe(enemy("theirs", north = 900.0, time = now - minute))
        assertEquals(listOf("mine", "theirs"), inbox.pictured().map { it.key }, "newest first")
        now += 25 * hour
        assertTrue(inbox.tick(at()).isEmpty())
        assertEquals(Freshness.STALE, inbox.own().single().freshness, "aged at the tick")
        assertEquals(Change.SILENT, inbox.remove("mine", now))
        assertFalse(inbox.owns("mine"))

        observe(enemy("turned", mine = true))
        assertEquals(Change.SILENT, observe(enemy("turned", identity = Identity.FRIEND, mine = true)))
        assertFalse(inbox.owns("turned"))
        assertEquals(Change.IGNORED, observe(enemy("friend", identity = Identity.FRIEND, mine = true)))
        assertEquals(Change.IGNORED, observe(enemy("planned", status = Status.ANTICIPATED, mine = true)))
        assertTrue(inbox.own().isEmpty())

        observe(enemy("theirs-now", mine = true))
        assertEquals(Change.RAISED, observe(enemy("theirs-now", north = 300.0)), "someone else's copy: a row, as anyone's")
        assertFalse(inbox.owns("theirs-now"))
        assertTrue(report("theirs-now").unread)
    }

    @Test
    fun `my own reports are capped as the rows are`() {
        repeat(Inbox.MAX_ROWS + 1) { observe(enemy("m$it", mine = true)) }
        assertEquals(Inbox.MAX_ROWS, inbox.own().size)
        assertFalse(inbox.owns("m0"), "the oldest goes first")
    }

    @Test
    fun `a report back on the map is as it was, quietly, unless it changed materially from its baseline`() {
        observe(enemy())
        inbox.markRead(listOf("u1"))
        inbox.remove("u1", now)
        assertEquals(Change.SILENT, observe(enemy()), "the same, back")
        assertFalse(report().unread)
        inbox.remove("u1", now)
        assertEquals(Change.RAISED, observe(enemy(north = 720.0)), "300 m away")
        assertTrue(report().unread)
        inbox.remove("u1", now)
        assertEquals(Change.SILENT, observe(enemy(north = 753.0)), "unread, back 33 m away")
        assertEquals(listOf("u1"), inbox.badged())
        inbox.remove("u1", now)
        assertEquals(Change.RAISED, observe(enemy(north = 786.0)), "66 m from its baseline")
    }

    @Test
    fun `bad uids and geometry are refused and counted`() {
        val bad =
            listOf(
                enemy(uid = "bad uid"),
                enemy().copy(points = emptyList()),
                enemy().copy(points = listOf(Point(Double.NaN, 24.0))),
                enemy().copy(points = List(Shape.MAX_POINTS + 1) { HOME }),
            )
        bad.forEach { assertEquals(Change.IGNORED, observe(it)) }
        assertEquals(4, inbox.refused)
        assertTrue(inbox.reports().isEmpty())
    }

    @Test
    fun `a bad copy made here is refused but not counted`() {
        val drawing = enemy().copy(points = emptyList())
        assertEquals(Change.IGNORED, inbox.observe(drawing, at(), audit = false))
        assertEquals(0, inbox.refused)
        assertEquals(Change.IGNORED, observe(drawing))
        assertEquals(1, inbox.refused)
        assertTrue(inbox.reports().isEmpty())
    }

    @Test
    fun `the read set survives a restart, and only a material change is new again`() {
        val read = ReadSet()
        inbox = Inbox(read)
        observe(enemy())
        observe(enemy("other", north = 1_000.0))
        assertTrue(inbox.markRead(listOf("u1", "nothing")))
        assertFalse(inbox.markRead(listOf("u1")), "already read")
        inbox = Inbox(ReadSet.parse(read.format()).value)
        assertEquals(Change.SILENT, observe(enemy()))
        assertEquals(Change.RAISED, observe(enemy("other", north = 1_000.0)))
        val again = ReadSet.parse(read.format()).value
        inbox = Inbox(again)
        now += 2 * minute
        assertEquals(Change.SILENT, observe(enemy()), "a later copy")
        assertEquals(Change.RESEEN, observe(enemy(north = 300.0)))
        inbox = Inbox(ReadSet.parse(again.format()).value)
        assertEquals(Change.RAISED, observe(enemy(north = 300.0)), "unread again after a restart too")
    }

    @Test
    fun `without a fix close and near pause, and every fresh report is listed without distances`() {
        area = UnitArea(listOf(square(5_000.0, 5_000.0, 2_000.0)), emptyList())
        observe(enemy("close"))
        me = null
        assertEquals(Change.SILENT, observe(enemy("far", north = 3_000.0)))
        assertEquals(Change.RAISED, observe(enemy("area", north = 6_000.0, east = 6_000.0)))
        assertEquals(listOf(Section.AREA, Section.NO_FIX), inbox.rows().keys.toList())
        assertEquals(listOf("far", "close"), keys(Section.NO_FIX))
        assertNull(report("far").distance)
        assertEquals(Band.CLOSE, report("close").band)
        assertEquals(2, inbox.badged().size)
    }

    @Test
    fun `inside an enemy area is here, and a line is measured to its nearest part`() {
        val inside = enemy().copy(points = square(-500.0, -500.0, 1_000.0).points, closed = true)
        observe(inside)
        assertEquals(0.0, report().distance)
        assertNull(report().bearing)
        val line = enemy("line").copy(points = listOf(HOME.at(-5_000.0, 1_000.0), HOME.at(5_000.0, 1_000.0)))
        assertEquals(Change.RAISED, observe(line))
        assertEquals(Band.NEAR, report("line").band)
        assertEquals(0, report("line").bearing)
    }
}
