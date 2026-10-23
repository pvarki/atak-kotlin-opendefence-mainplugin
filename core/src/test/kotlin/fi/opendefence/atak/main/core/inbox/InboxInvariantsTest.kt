package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.item.RequestState
import fi.opendefence.atak.main.core.relevance.Freshness
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Seeded random sequences of everything the map, the user and family plugins can do, checking after every step that
 * the badge equals the unread reports plus the posts that need me, that no row appears twice, that at most one alert
 * fires per window, and that the caps hold.
 */
class InboxInvariantsTest {
    @Test
    fun `the invariants hold over seeded random sequences`() {
        val runs = (1..SEEDS).map { Run(Random(it), "seed $it").apply { go() } }
        // The sequences reach what the invariants guard: alerts and the row cap.
        assertTrue(runs.all { it.fired.isNotEmpty() })
        assertTrue(runs.count { it.inbox.dropped > 0 } > SEEDS / 2)
    }

    private class Run(
        val random: Random,
        val name: String,
    ) {
        val start = 1_000_000L
        var elapsed = start
        var now = 1_800_000_000_000L
        var me: Fix? = Fix(HOME.lat, HOME.lon, start)
        var area: UnitArea? = null
        var radius = InboxPrefs.RADIUS_DEFAULT
        var quiet = false
        val countsArea = random.nextBoolean()
        val inbox = Inbox(ReadSet(), countsArea)
        val gate = AlertGate(start)
        val fired = mutableListOf<Long>()

        fun at() = Situation(me, area, now, radius)

        fun go() {
            repeat(STEPS) { step ->
                when (random.nextInt(100)) {
                    in 0..59 -> {
                        sighting().let { offer(it.uid, inbox.observe(it, at())) }
                    }

                    in 60..61 -> {
                        inbox.remove(uid(), now)
                    }

                    in 62..73 -> {
                        move()
                    }

                    in 74..78 -> {
                        inbox.markRead(
                            inbox
                                .rows()
                                .values
                                .flatten()
                                .map { it.key }
                                .filter { random.nextInt(16) == 0 }, // few, so many stay unread
                        )
                    }

                    in 79..91 -> {
                        post()
                    }

                    in 92..94 -> {
                        inbox.clear(source(), "p${random.nextInt(POST_IDS)}")
                    }

                    else -> {
                        quiet = random.nextInt(4) == 0
                    }
                }
                gate.due(elapsed, quiet)?.let(::fired)
                check("$name, step $step")
            }
        }

        fun uid() = if (random.nextInt(50) == 0) "bad uid" else "u${random.nextInt(UIDS)}"

        fun source() = "fi.opendefence.atak.s${random.nextInt(SOURCES)}"

        fun sighting(): Sighting {
            val identity =
                listOf(Identity.HOSTILE, Identity.HOSTILE, Identity.HOSTILE, Identity.UNKNOWN, Identity.FRIEND, Identity.NEUTRAL, null)
            val status = List(8) { Status.PRESENT } + Status.ANTICIPATED + Status.DESTROYED
            val there = HOME.at(random.nextDouble(-8_000.0, 8_000.0), random.nextDouble(-8_000.0, 8_000.0))
            val points =
                when (random.nextInt(20)) {
                    0 -> listOf(Point(Double.NaN, 0.0))
                    1 -> square(random.nextDouble(-3_000.0, 3_000.0), random.nextDouble(-3_000.0, 3_000.0), 800.0).points
                    else -> listOf(there)
                }
            return Sighting(
                uid(),
                identity.random(random),
                null,
                "a-h-G",
                points,
                closed = points.size > 1,
                observedAt = now - random.nextLong(-HOUR, 30 * HOUR),
                receivedAt = now,
                status = status.random(random),
                count = random.nextInt(1, 6),
                echelon = Echelon.entries.random(random),
                activity = Activity.entries.random(random),
                mine = random.nextInt(20) == 0,
            )
        }

        fun move() {
            val seconds = random.nextLong(0, 60)
            elapsed += seconds * 1_000
            now += seconds * 1_000 + if (random.nextInt(30) == 0) random.nextLong(-2 * HOUR, 2 * HOUR) else 0
            me =
                if (random.nextInt(10) == 0) {
                    null
                } else {
                    HOME.at(random.nextDouble(-4_000.0, 4_000.0), random.nextDouble(-4_000.0, 4_000.0)).let { Fix(it.lat, it.lon, elapsed) }
                }
            radius = (InboxPrefs.RADII + 2_500).random(random)
            area = if (random.nextBoolean()) UnitArea(emptyList(), listOf(point(east = 5_000.0))) else null
            inbox.tick(at()).forEach { (key, change) -> offer(key, change) }
        }

        fun post() {
            val kind = PostKind.entries.random(random)
            val state = if (kind == PostKind.SENT || random.nextBoolean()) RequestState.entries.random(random) else null
            val ttl = random.nextLong(1, InboxPost.TTL_MAX_MS)
            val post =
                Post(
                    source(),
                    "p${random.nextInt(POST_IDS)}",
                    kind,
                    "T${random.nextInt(3)}",
                    state = state,
                    urgent = random.nextBoolean(),
                    ttlMs = ttl,
                )
            offer(post.key, inbox.post(post, now))
        }

        fun offer(
            key: String,
            change: Change,
        ) {
            inbox.alert(key, change)?.let { fired(gate.offer(it, elapsed, quiet)) }
        }

        fun fired(alert: Alert) {
            if (alert.action == Action.NONE) return
            assertTrue(elapsed - start >= AlertGate.GRACE_MS, "$name: nothing during the grace")
            assertTrue(fired.lastOrNull()?.let { elapsed - it >= AlertGate.WINDOW_MS } != false, "$name: one alert per window")
            assertTrue(alert.count >= 1)
            fired += elapsed
        }

        fun check(where: String) {
            val rows = inbox.rows().values.flatten()
            val reports = inbox.reports()
            assertEquals(rows.size, rows.map { it.key }.toSet().size, "$where: a row twice")
            assertEquals(reports.size, reports.map { it.key }.toSet().size, "$where: a report twice")
            assertTrue(reports.size <= Inbox.MAX_ROWS, "$where: the row cap")
            val own = inbox.own()
            assertTrue(own.size <= Inbox.MAX_ROWS, "$where: my own reports' cap")
            assertTrue(own.none { it.unread || inbox.has(it.key) }, "$where: my own reports are read and never rows")
            val notices = rows.filterIsInstance<Notice>()
            val bySource = notices.groupBy { it.post.source }
            assertTrue(bySource.size <= Inbox.MAX_SOURCES && bySource.values.all { it.size <= Inbox.MAX_POSTS_PER_SOURCE }, where)
            val counted =
                reports.count {
                    it.unread &&
                        it.standing == Standing.LIVE &&
                        it.freshness != Freshness.STALE &&
                        it.sighting.status != Status.DESTROYED &&
                        (it.band == Band.CLOSE || it.band == Band.NEAR || (it.band == Band.AREA && countsArea))
                }
            val needs = notices.count { it.post.kind == PostKind.NEEDS }
            assertEquals(
                counted + needs,
                inbox.badged().size,
                "$where: the badge is the unread reports plus what needs me",
            )
            assertFalse(reports.any { it.unread && (it.standing != Standing.LIVE || it.sighting.status == Status.DESTROYED) }, where)
            assertTrue(inbox.unread().all { it.unread }, where)
        }
    }

    private companion object {
        const val SEEDS = 25
        const val STEPS = 2_000
        const val UIDS = 600
        const val SOURCES = 6
        const val POST_IDS = 60
        const val HOUR = 3_600_000L
    }
}
