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
    var me: Fix? = Fix(HOME.lat, HOME.lon, 0)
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
    fun `my unit's area counts on the badge unless the owner says otherwise`() {
        area = UnitArea(listOf(square(5_000.0, 5_000.0, 2_000.0)), emptyList())
        assertEquals(Change.RAISED, observe(enemy(north = 6_000.0, east = 6_000.0)))
        assertEquals(listOf("u1"), keys(Section.AREA))
        assertEquals(1, inbox.badged().size)
        assertEquals(Level.NEAR, inbox.alert("u1", Change.RAISED), "in my unit's area")
        inbox = Inbox(areaOnBadge = false)
        observe(enemy(north = 6_000.0, east = 6_000.0))
        assertEquals(0, inbox.badged().size)
        assertNull(inbox.alert("u1", Change.RAISED), "off the badge: no alert either")
        assertEquals(1, inbox.unread().size)
    }

    @Test
    fun `the same copy again is ignored, even received later`() {
        val s = enemy()
        observe(s)
        assertEquals(Change.IGNORED, observe(s))
        assertEquals(Change.IGNORED, observe(s.copy(receivedAt = now + minute)))
    }

    @Test
    fun `a move is silent unless it changes band, and says how far`() {
        observe(enemy(north = 1_200.0))
        inbox.markRead(listOf("u1"))
        assertEquals(Change.SILENT, observe(enemy(north = 1_500.0)))
        assertFalse(report().unread)
        assertNear(300.0, report().moved, 3.0)
        assertEquals(Change.SILENT, observe(enemy(north = 1_250.0)))
        assertNull(report().moved, "50 m is jitter")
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
                enemy(identity = Identity.UNKNOWN, north = 1_000.0, time = now + 2 * minute) to Change.RESEEN,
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
    fun `what is no material change stays read`() {
        observe(enemy(north = 1_000.0, count = 3, activity = Activity.FIRING, echelon = Echelon.PLATOON))
        inbox.markRead(listOf("u1"))
        listOf(
            enemy(north = 1_000.0, count = 2, activity = Activity.FIRING, echelon = Echelon.PLATOON),
            enemy(north = 1_000.0, count = 2, activity = Activity.MOVING, echelon = Echelon.PLATOON),
            enemy(north = 1_000.0, count = 2, activity = Activity.MOVING, echelon = Echelon.SECTION),
            enemy(north = 1_000.0, count = 2, activity = Activity.MOVING, echelon = Echelon.SECTION, time = now + minute),
            enemy(north = 2_300.0, count = 2, activity = Activity.MOVING, echelon = Echelon.SECTION, time = now + minute),
        ).forEach { assertEquals(Change.SILENT, observe(it), "$it") }
        assertFalse(report().unread)
        assertEquals(Band.NEAR, report().band, "inside near's margin")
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
        assertEquals(Change.RESEEN, observe(enemy("stale", north = 1_000.0)), "a fresh copy brings it back")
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
        assertEquals(Change.IGNORED, observe(enemy(mine = true)))
        assertFalse(inbox.has("u1"))
        observe(enemy())
        assertEquals(Change.SILENT, observe(enemy(north = 100.0, mine = true)))
        assertFalse(report().unread)
        now += 3 * minute
        assertEquals(Change.RESEEN, observe(enemy(north = 100.0)), "someone else's again")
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
    fun `the read set survives a restart, and a newer report is new again`() {
        val read = ReadSet()
        inbox = Inbox(read)
        observe(enemy())
        observe(enemy("other", north = 1_000.0))
        assertTrue(inbox.markRead(listOf("u1", "nothing")))
        assertFalse(inbox.markRead(listOf("u1")), "already read")
        inbox = Inbox(ReadSet.parse(read.format()).value)
        assertEquals(Change.SILENT, observe(enemy()))
        assertEquals(Change.RAISED, observe(enemy("other", north = 1_000.0)))
        inbox = Inbox(ReadSet.parse(read.format()).value)
        now += 2 * minute
        assertEquals(Change.RAISED, observe(enemy()))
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
