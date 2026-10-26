package fi.opendefence.atak.main.core

import fi.opendefence.atak.main.core.Timings.Via
import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals

class TimingsTest {
    private var now = 0L
    private val lines = mutableListOf<String>()
    private val timings = Timings({ now }, { lines.add(it) })
    private val t0 = 1_800_000_000_000L

    @Test
    fun `a round counts the opening tap, the taps and the placing tap, then its first send ends it`() {
        now = 1_000
        timings.start()
        now = 1_400
        timings.tap() // Place
        timings.tap() // the map
        now = 5_200
        timings.placed("odmain-1", Identity.HOSTILE)
        timings.tap() // the usual chip
        now = 7_100
        timings.sent(listOf("odmain-1", "odmain-2"), Via.FAVOURITE)
        assertEquals(
            listOf("timing placed kind=enemy taps=3 ms=4200", "timing sent kind=enemy taps=4 ms=6100 via=favourite"),
            lines,
        )
        timings.tap()
        timings.placed("odmain-3", Identity.HOSTILE)
        timings.sent(listOf("odmain-1"), Via.ROLE)
        assertEquals(2, lines.size, "a re-send and a later placing, outside a round: nothing")
    }

    @Test
    fun `only the round's first mark is timed, and only its send`() {
        timings.start()
        timings.placed("odmain-1", Identity.FRIEND)
        timings.placed("odmain-2", Identity.FRIEND) // its firing area, in the same placement
        timings.sent(listOf("odmain-2"), Via.FEED)
        now = 300
        timings.sent(listOf("odmain-1"), Via.FEED)
        assertEquals(listOf("timing placed kind=friendly taps=1 ms=0", "timing sent kind=friendly taps=1 ms=300 via=feed"), lines)
    }

    @Test
    fun `a round's kind is the side of the identity chosen at Place, its first mark's`() {
        listOf(Identity.FRIEND, Identity.NEUTRAL, Identity.UNKNOWN, Identity.HOSTILE).forEachIndexed { i, identity ->
            timings.start()
            timings.placed("odmain-$i", identity)
            timings.placed("odmain-x$i", if (identity == Identity.FRIEND) Identity.HOSTILE else Identity.FRIEND) // not the round's
            timings.sent(listOf("odmain-$i"), Via.ROLE)
        }
        assertEquals(
            listOf("friendly", "enemy", "enemy", "enemy").flatMap { kind ->
                listOf("timing placed kind=$kind taps=1 ms=0", "timing sent kind=$kind taps=1 ms=0 via=role")
            },
            lines,
        )
    }

    @Test
    fun `nothing is told outside a round`() {
        timings.tap()
        timings.placed("odmain-1", Identity.HOSTILE)
        timings.sent(listOf("odmain-1"), Via.ROLE)
        timings.undone("odmain-1")
        assertEquals(emptyList(), lines)
    }

    @Test
    fun `an Edit before placing ends the round, and one after goes on to its mark's send`() {
        timings.start()
        timings.edit()
        timings.placed("odmain-1", Identity.HOSTILE) // the Edit's copy
        timings.sent(listOf("odmain-1"), Via.ROLE)
        assertEquals(emptyList(), lines, "before placing")
        timings.start()
        timings.placed("odmain-2", Identity.HOSTILE)
        timings.edit()
        timings.tap() // Save
        timings.placed("odmain-3", Identity.HOSTILE) // a copy of it
        timings.sent(listOf("odmain-3"), Via.ROLE)
        timings.sent(listOf("odmain-2"), Via.ROLE)
        assertEquals(listOf("timing placed kind=enemy taps=1 ms=0", "timing sent kind=enemy taps=2 ms=0 via=role"), lines)
    }

    @Test
    fun `undoing the round's mark ends it, and undoing another ends nothing`() {
        timings.start()
        timings.placed("odmain-3", Identity.UNKNOWN)
        timings.undone("odmain-4")
        timings.sent(listOf("odmain-3"), Via.ROLE)
        timings.start()
        timings.placed("odmain-5", Identity.UNKNOWN)
        timings.undone("odmain-5")
        timings.placed("odmain-6", Identity.UNKNOWN)
        timings.sent(listOf("odmain-5", "odmain-6"), Via.PROVIDER)
        assertEquals(
            listOf(
                "timing placed kind=enemy taps=1 ms=0",
                "timing sent kind=enemy taps=1 ms=0 via=role",
                "timing placed kind=enemy taps=1 ms=0",
            ),
            lines,
        )
    }

    @Test
    fun `a new round starts over`() {
        timings.start()
        timings.tap()
        timings.placed("odmain-1", Identity.HOSTILE)
        now = 50
        timings.start()
        timings.sent(listOf("odmain-1"), Via.ROLE)
        now = 80
        timings.placed("odmain-2", Identity.FRIEND)
        timings.sent(listOf("odmain-2"), Via.PROVIDER)
        assertEquals(
            listOf(
                "timing placed kind=enemy taps=2 ms=0",
                "timing placed kind=friendly taps=1 ms=30",
                "timing sent kind=friendly taps=1 ms=30 via=provider",
            ),
            lines,
        )
    }

    @Test
    fun `an arrival is its time less the CoT time, by side`() {
        timings.arrived(Identity.HOSTILE, t0, t0 + 850)
        now += 1_000
        timings.arrived(Identity.UNKNOWN, t0, t0)
        now += 1_000
        timings.arrived(Identity.FRIEND, t0, t0 + 12)
        now += 1_000
        timings.arrived(null, t0, t0 + 3)
        assertEquals(
            listOf(
                "timing arrived kind=enemy ms=850",
                "timing arrived kind=enemy ms=0",
                "timing arrived kind=friendly ms=12",
                "timing arrived kind=friendly ms=3",
            ),
            lines,
            "a plain line or area of ours has no identity",
        )
    }

    @Test
    fun `an arrival is clamped, and one before its CoT time is skew`() {
        timings.arrived(Identity.HOSTILE, t0, t0 - 5)
        now += 1_000
        timings.arrived(Identity.HOSTILE, t0, t0 - 90_000)
        now += 1_000
        timings.arrived(Identity.HOSTILE, t0, t0 + 2 * Timings.MAX_MS)
        now += 1_000
        timings.arrived(Identity.HOSTILE, t0, t0 + Timings.MAX_MS)
        assertEquals(
            listOf(
                "timing arrived kind=enemy ms=-5 skew=1",
                "timing arrived kind=enemy ms=-60000 skew=1",
                "timing arrived kind=enemy ms=3600000",
                "timing arrived kind=enemy ms=3600000",
            ),
            lines,
        )
    }

    @Test
    fun `a flood of arrivals tells one a second, and how many it left out`() {
        (0..3).forEach {
            now = it * 300L
            timings.arrived(Identity.HOSTILE, t0, t0 + it)
        }
        now = 1_000
        timings.arrived(Identity.HOSTILE, t0, t0 + 7)
        assertEquals(listOf("timing arrived kind=enemy ms=0", "timing arrived kind=enemy ms=7 dropped=3"), lines)
        now = 1_100
        timings.arrived(Identity.HOSTILE, t0, t0)
        timings.arrived(Identity.HOSTILE, t0, t0)
        now = 1_999
        timings.due()
        assertEquals(2, lines.size, "not yet")
        now = 2_000
        timings.due()
        timings.due()
        assertEquals("timing dropped arrivals=2", lines.last(), "told once")
        assertEquals(3, lines.size)
        now = 2_001
        timings.arrived(Identity.HOSTILE, t0, t0)
        assertEquals("timing arrived kind=enemy ms=0", lines.last(), "the next one at once")
    }
}
