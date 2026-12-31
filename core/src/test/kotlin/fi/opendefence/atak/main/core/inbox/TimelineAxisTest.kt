package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.ContentChange
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.HistoryRow
import fi.opendefence.atak.main.core.send.ListedFeed
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TimelineAxisTest {
    private val minute = 60_000L
    private val hour = TimelineHours.HOUR_MS
    private val day = TimelineHours.DAY_MS
    private val week = TimelineHours.WINDOW_MS
    private val noon = 1_792_238_400_000L // 2026-10-17T12:00:00Z, a Saturday
    private val helsinki = 3 * hour // EEST

    private fun axis(
        now: Long,
        offset: Long = 0,
    ) = TimelineAxis(now, fixed(offset), hourPx = 60f, lead = 10f, trail = 20f)

    // A clock that never changes.
    private fun fixed(offset: Long) = LocalClock({ offset }, noon, noon)

    private fun row(
        uid: String,
        at: Long,
        kind: ContentKind = ContentKind.ADDED,
    ) = HistoryRow(ContentChange(kind, uid, "ANDROID-b", "a-h-G", uid), at)

    // Symbols 30 wide and 4 apart at least; a count mark's words 40 wide, or its '+4' 10, unless said.
    private fun place(
        xs: List<Float>,
        tails: List<Float>,
        maxRows: Int = Int.MAX_VALUE,
        limit: Float = 1_000f,
        cuts: List<Float> = tails,
        counted: (List<Int>) -> Words = { Words(40f, 40f, 10f) },
    ) = TimelineAxis.place(xs, tails.zip(cuts) { t, c -> Words(t, c) }, 30f, limit, gap = 4f, maxRows = maxRows, counted = counted)

    @Test
    fun `older lies left and now at the right end, 7 days back, an hour a set width`() {
        val axis = axis(noon)
        assertEquals(7 * day, week, "as far back as a feed's history is read, and Direct's seen log keeps")
        assertEquals(SeenLog.KEEP_MS, week)
        assertEquals(noon - week, axis.from)
        assertEquals(10f, axis.x(axis.from), "after the lead")
        assertEquals(10f + 168 * 60f, axis.x(noon))
        assertEquals(10f + 168 * 60f + 20f, axis.width, "and the trail")
        assertEquals(10f + 167.5f * 60f, axis.x(noon - 30 * minute))
        assertEquals(10f - 60f, axis.x(axis.from - hour), "older than 7 days: before the left end")
        assertEquals(noon - 30 * minute, axis.time(axis.x(noon - 30 * minute)))
        assertEquals(axis.from, axis.time(10f))
        assertEquals(60f, axis.hourPx)
    }

    @Test
    fun `each local hour of the 7 days is a tick, and each midnight a day change`() {
        val now = noon + 9 * hour + 20 * minute // 00:20 in Helsinki
        val ticks = axis(now, helsinki).ticks()
        assertEquals(7 * 24, ticks.size)
        assertEquals(now - week + 40 * minute, ticks.first().time, "the first whole hour")
        assertEquals("0100", ticks.first().label)
        assertEquals("0000", ticks.last().label)
        assertEquals(axis(now, helsinki).x(ticks.last().time), ticks.last().x)
        val midnights = (6 downTo 0).map { now - 20 * minute - it * day }
        assertEquals(midnights, ticks.filter { it.midnight }.map { it.time })
        assertEquals(midnights, axis(now, helsinki).midnights, "the day changes, oldest first")
        assertEquals((6 downTo 0).map { noon - 12 * hour - it * day }, axis(noon).midnights, "7 days back is not one")
        assertEquals("00", ticks.last().short)
        assertEquals("13", Tick(0, 0f, 13, 30).short, "the hour alone")
    }

    @Test
    fun `ticks follow a zone of half hours, and a now on the hour has its tick`() {
        val ticks = axis(noon, 30 * minute).ticks()
        assertEquals(noon - week + 30 * minute, ticks.first().time)
        assertEquals("1300", ticks.first().label)
        val onTheHour = axis(noon).ticks()
        assertEquals(noon, onTheHour.last().time, "now itself")
        assertEquals("1200", onTheHour.last().label)
        assertEquals(noon - 12 * hour, onTheHour.last { it.midnight }.time)
        assertEquals("1000", axis(noon, -3 * hour).ticks().first().label, "west of UTC")
    }

    @Test
    fun `ticks every half hour, or every few hours, on the local clock`() {
        val now = noon + 9 * hour + 20 * minute // 00:20 in Helsinki
        val halves = axis(now, helsinki).ticks(30 * minute)
        assertEquals(7 * 48, halves.size)
        assertEquals(listOf("0030", "0100"), halves.take(2).map { it.label })
        assertEquals("2330", halves[halves.size - 2].label)
        assertEquals(List(7) { "0000" }, halves.filter { it.midnight }.map { it.label }, "a half hour is never midnight")
        val sixes = axis(now, helsinki).ticks(6 * hour)
        assertEquals(listOf("0600", "1200", "1800", "0000"), sixes.takeLast(4).map { it.label })
        assertEquals(List(7) { "0000" }, axis(now, helsinki).ticks(day).map { it.label }, "a day, at each midnight")
        assertFailsWith<IllegalArgumentException> { axis(now).ticks(7 * hour) }
        assertFailsWith<IllegalArgumentException> { axis(now).ticks(0) }
    }

    @Test
    fun `across summer time's end, each midnight, hour and day is the clock's at its instant`() {
        val change = 1_792_890_000_000L // 2026-10-25T01:00Z: Helsinki goes from +3 h to +2 h
        val now = 1_793_361_600_000L // Friday 2026-10-30T12:00Z
        val clock = LocalClock({ if (it < change) 3 * hour else 2 * hour }, now - week, now)
        val axis = TimelineAxis(now, clock, hourPx = 60f, lead = 10f, trail = 20f)
        val sunday = change - 4 * hour // Sunday's 00:00, at +3 h
        assertEquals(listOf(-1, 0).map { sunday + it * day } + (1..5).map { sunday + it * day + hour }, axis.midnights)
        val ticks = axis.ticks()
        assertEquals(
            listOf("0200", "0300", "0300", "0400"),
            ticks.filter { it.time in change - 2 * hour..change + hour }.map { it.label },
        )
        assertEquals("1300", ticks.single { it.time == sunday - 11 * hour }.label, "a week back, at that week's offset")
        assertEquals(listOf(7, 6, 5, 4, 3, 2, 1, 0), axis.days.map { it.back })
        assertEquals(listOf(5, 6, 7, 1, 2, 3, 4, 5), axis.days.map { it.weekday })
        assertEquals(AxisDay(5, 7, 25), TimelineAxis.day(sunday + 30 * minute, now, clock), "00:30 at +3 h is Sunday the 25th")
        assertEquals(listOf(23, 24, 25, 26, 27, 28, 29, 30), axis.days.map { it.date })
    }

    @Test
    fun `the span opens on the last 24 h, from their oldest change to now, an hour at least`() {
        assertEquals(5 * hour, TimelineAxis.span(listOf(noon - 2 * hour, noon - 5 * hour), noon))
        assertEquals(hour, TimelineAxis.span(listOf(noon - 10 * minute), noon), "never under an hour")
        assertEquals(day, TimelineAxis.span(emptyList(), noon), "no change: the whole 24 h")
        assertEquals(day, TimelineAxis.span(listOf(noon - 30 * hour, noon - 6 * day), noon), "none in the 24 h")
        assertEquals(3 * hour, TimelineAxis.span(listOf(noon - 30 * hour, noon - 3 * hour), noon), "older ones a zoom away")
        assertEquals(300f, TimelineAxis.hourPx(4 * hour, 1_200f), "4 h across 1200 px")
    }

    @Test
    fun `a zoom halves or doubles the span, within an hour and the 7 days`() {
        assertEquals(2 * hour, TimelineAxis.zoom(4 * hour, inward = true))
        assertEquals(8 * hour, TimelineAxis.zoom(4 * hour, inward = false))
        assertEquals(hour, TimelineAxis.zoom(90 * minute, inward = true))
        assertEquals(hour, TimelineAxis.zoom(hour, inward = true), "in all the way")
        assertEquals(32 * hour, TimelineAxis.zoom(16 * hour, inward = false))
        assertEquals(2 * day, TimelineAxis.zoom(day, inward = false), "past the 24 h it opens on")
        assertEquals(week, TimelineAxis.zoom(4 * day, inward = false))
        assertEquals(week, TimelineAxis.zoom(week, inward = false), "out all the way, never past the 7 days")
    }

    @Test
    fun `ticks are as fine as their labels allow`() {
        assertEquals(30 * minute, TimelineAxis.step(hourPx = 200f, apart = 60f))
        assertEquals(hour, TimelineAxis.step(hourPx = 100f, apart = 60f))
        assertEquals(2 * hour, TimelineAxis.step(hourPx = 40f, apart = 60f))
        assertEquals(3 * hour, TimelineAxis.step(hourPx = 25f, apart = 60f))
        assertEquals(6 * hour, TimelineAxis.step(hourPx = 12f, apart = 60f))
        assertEquals(day, TimelineAxis.step(hourPx = 3f, apart = 60f))
        assertEquals(day, TimelineAxis.step(hourPx = 1f, apart = 60f), "the coarsest at worst")
    }

    @Test
    fun `labels keep their minutes up to 3 h apart, else lose them to stay dense, with an unlabelled tick each hour`() {
        assertEquals(
            Scale(30 * minute, short = false, minor = null),
            TimelineAxis.scale(200f, apart = 60f, shortApart = 30f, minorApart = 8f),
        )
        assertEquals(Scale(hour, short = false, minor = 30 * minute), TimelineAxis.scale(100f, 60f, 30f, 8f), "half hours between")
        assertEquals(Scale(hour, short = false, minor = null), TimelineAxis.scale(100f, 60f, 30f, minorApart = 60f), "too close")
        assertEquals(Scale(2 * hour, short = false, minor = hour), TimelineAxis.scale(40f, 60f, 30f, 8f), "1300 every 2 h")
        assertEquals(Scale(3 * hour, short = false, minor = hour), TimelineAxis.scale(25f, 60f, 30f, 8f), "1300 every 3 h")
        // 6 h with minutes: the hour alone, every 2 h.
        assertEquals(Scale(2 * hour, short = true, minor = hour), TimelineAxis.scale(16f, 60f, 30f, 8f), "every 2 h, a tick each")
        assertEquals(Scale(6 * hour, short = true, minor = null), TimelineAxis.scale(6f, 60f, 30f, 8f), "every 6 h, too close for each")
        val days = TimelineAxis.scale(2f, 60f, 30f, 8f)
        assertEquals(Scale(day, short = true, minor = 6 * hour), days, "the days alone, a tick each 6 h")
        assertTrue(days.days)
        assertFalse(TimelineAxis.scale(6f, 60f, 30f, 8f).days)
    }

    @Test
    fun `a mark's short name leaves off its date-time group`() {
        assertEquals("TULIALUE TA 1K", TimelineAxis.short("162245OCT26-TULIALUE TA 1K"))
        assertEquals("TULIALUE TA 1K", TimelineAxis.short("162245BOCT2026-TULIALUE TA 1K"))
        assertEquals("TULIALUE", TimelineAxis.short("162245OCT26 TULIALUE"), "a space")
        assertEquals("BMP", TimelineAxis.short("010203jan27-  BMP"), "any case, spaces after")
        assertEquals("162245OCT26", TimelineAxis.short("162245OCT26"), "a stamp only stays")
        assertEquals("162245BOCT2026", TimelineAxis.short("162245BOCT2026"))
        assertEquals("162245OCT26-", TimelineAxis.short("162245OCT26-"))
        assertEquals("162245OCT26- ", TimelineAxis.short("162245OCT26- "), "nothing after it")
        assertEquals("X162245OCT26-A", TimelineAxis.short("X162245OCT26-A"), "not leading")
        assertEquals("ANTI-TANK POS…", TimelineAxis.short("162245OCT26-ANTI-TANK POSITION"), "cut")
        assertEquals("ABC…", TimelineAxis.short("ABCDE", max = 4))
    }

    // [slots] by their oldest member, as the marks were given.
    private fun given(slots: List<Slot>) = slots.sortedBy { it.members.first() }

    // The marks in [slots]: none left out, none twice; none passing 0 or [limit]; a row's 4 apart at least.
    private fun assertLaidOut(
        slots: List<Slot>,
        n: Int,
        limit: Float = 1_000f,
    ) {
        assertEquals((0 until n).toList(), slots.flatMap { it.members }.sorted())
        slots.forEach { assertTrue(it.left >= 0f && it.right <= limit, "within the axis: $it") }
        slots.groupBy { it.row }.values.forEach { row ->
            row.sortedBy { it.at }.zipWithNext().forEach { (a, b) -> assertTrue(a.right + 4f <= b.left, "apart: $a $b") }
        }
    }

    @Test
    fun `a mark is its symbol at its time, then its words, before it where they do not fit before now`() {
        val placed = given(place(listOf(5f, 100f, 400f, 440f), listOf(50f, 80f, 80f, 80f), limit = 450f, cuts = List(4) { 20f }))
        assertEquals(Slot(listOf(0), 0, 0f, 0f, 80f), placed[0], "never before 0")
        assertEquals(Slot(listOf(1), 0, 85f, 85f, 195f), placed[1], "centred on its time, its words after it")
        assertEquals(Slot(listOf(3), 0, 420f, 340f, 450f), placed[3], "the newest, moved in to end at now: its words before it")
        assertEquals(Slot(listOf(2), 1, 385f, 305f, 415f), placed[2], "the one before it, crowded up a row, as near now")
        assertTrue(placed[3].before)
        assertFalse(placed[1].before)
        assertFalse(placed[0].merged)
        assertEquals(0, placed[0].newest)
    }

    @Test
    fun `under the newest's words, a mark keeps its own place, the newest giving up words for it`() {
        val one = given(place(listOf(5f, 100f, 400f, 440f), listOf(50f, 80f, 80f, 80f), limit = 450f, maxRows = 1, cuts = List(4) { 20f }))
        assertEquals(listOf(listOf(0), listOf(1), listOf(2), listOf(3)), one.map { it.members }, "none merged: their symbols do not touch")
        assertEquals(Slot(listOf(3), 0, 420f, 420f, 450f), one[3], "the newest, no room left for its words")
        assertEquals(Slot(listOf(2), 0, 385f, 305f, 415f), one[2], "the older one's words before it, where the room is free")
        assertEquals(Slot(listOf(1), 0, 85f, 85f, 195f), one[1])
        // Where it has room left, cut to begin past the symbol before it.
        val cut = given(place(listOf(20f, 300f), listOf(40f, 300f), limit = 330f, maxRows = 1, cuts = List(2) { 20f }))
        assertEquals(Slot(listOf(1), 0, 285f, 39f, 315f), cut[1])
        assertEquals(Slot(listOf(0), 0, 5f, 5f, 35f), cut[0])
        // Of two rows' newest, neither keeping any, the older gives them up.
        val older = given(place(listOf(200f, 260f, 290f), List(3) { 60f }, limit = 300f, maxRows = 2, cuts = List(3) { 60f }))
        assertEquals(Slot(listOf(2), 0, 270f, 210f, 300f), older[2], "the newest keeps its words")
        assertEquals(Slot(listOf(1), 1, 245f, 245f, 275f), older[1])
        assertEquals(Slot(listOf(0), 1, 185f, 125f, 215f), older[0], "its words before it, where the room is free")
        // A mark touching the oldest of a row merges with it, rather than the newest give up its words.
        val merged = given(place(listOf(240f, 260f, 290f), List(3) { 60f }, limit = 300f, maxRows = 2, cuts = List(3) { 60f }))
        assertEquals(listOf(Slot(listOf(0, 1), 1, 245f, 205f, 275f, bare = 10f), Slot(listOf(2), 0, 270f, 210f, 300f)), merged)
    }

    @Test
    fun `words cut to the wider room, after the symbol or before it`() {
        val after = place(listOf(100f), listOf(200f), limit = 260f, cuts = listOf(20f))
        assertEquals(Slot(listOf(0), 0, 85f, 85f, 260f), after.single(), "cut to end at now")
        val before = place(listOf(100f), listOf(200f), limit = 160f, cuts = listOf(20f))
        assertEquals(Slot(listOf(0), 0, 85f, 0f, 115f), before.single(), "else cut to begin at 0, the wider")
    }

    @Test
    fun `marks that crowd stack upward and never overlap`() {
        val xs = listOf(100f, 120f, 160f, 165f, 194f, 300f)
        val tails = listOf(20f, 20f, 20f, 0f, 0f, 20f)
        assertEquals(listOf(1, 0, 2, 1, 0, 0), given(place(xs, tails)).map { it.row }, "the lowest row where its words fit")
        assertEquals(listOf(0, 1, 2), given(place(listOf(50f, 50f, 50f), List(3) { 0f })).map { it.row }, "at one time")
        assertEquals(listOf(0, 0), place(listOf(15f, 49f), listOf(0f, 0f)).map { it.row }, "clear by the gap")
        assertEquals(emptyList(), place(emptyList(), emptyList()))
        assertFailsWith<IllegalArgumentException> { place(listOf(1f), emptyList()) }
        assertFailsWith<IllegalArgumentException> { place(listOf(1f), listOf(1f), maxRows = 0) }
    }

    @Test
    fun `a full lane cuts the words of older marks before it merges, and keeps marks whose symbols do not touch`() {
        fun words(slots: List<Slot>) = given(slots).map { it.right - it.left - 30f }
        // One row, symbols 40 apart: each keeps its own mark, the older ones giving up their words.
        val one = place(listOf(20f, 60f, 100f), List(3) { 90f }, maxRows = 1, cuts = List(3) { 20f })
        assertEquals(listOf(listOf(0), listOf(1), listOf(2)), given(one).map { it.members })
        assertEquals(listOf(0f, 0f, 90f), words(one), "the symbol alone, but for the newest")
        assertLaidOut(one, 3)
        // Room for some of its words: cut to it, not under its cut.
        assertEquals(listOf(66f, 90f), words(place(listOf(20f, 120f), List(2) { 90f }, maxRows = 1, cuts = List(2) { 20f })))
        val short = place(listOf(20f, 70f), List(2) { 90f }, maxRows = 1, cuts = List(2) { 20f })
        assertEquals(listOf(0f, 90f), words(short), "16 left is under its cut: the symbol alone")
        // A row up keeps an older mark's words whole; with none, the row with the most room cuts them.
        val two = place(listOf(200f, 100f, 260f), listOf(200f, 300f, 50f), maxRows = 2, cuts = List(3) { 20f })
        assertEquals(listOf(1, 0, 0), given(two).map { it.row })
        assertEquals(listOf(200f, 126f, 50f), words(two))
        val roomy = place(listOf(150f, 200f, 290f, 300f), listOf(150f, 100f, 100f, 100f), maxRows = 2, cuts = List(4) { 20f })
        assertEquals(listOf(1, 0, 1, 0), given(roomy).map { it.row }, "the row where it has the most room")
    }

    @Test
    fun `a mark's words run before its symbol where they do not fit after it and the room on its left is free`() {
        // Two marks a symbol and a little apart: the older's words before it, the newer's after it.
        val slots = given(place(listOf(200f, 250f), List(2) { 100f }, maxRows = 1, cuts = List(2) { 40f }))
        assertEquals(Slot(listOf(0), 0, 185f, 85f, 215f), slots[0])
        assertEquals(Slot(listOf(1), 0, 235f, 235f, 365f), slots[1])
        // Where the room is the older one's, its words after it keep it.
        val taken = given(place(listOf(100f, 250f, 300f), List(3) { 100f }, maxRows = 1, cuts = List(3) { 40f }))
        assertEquals(listOf(100f, 0f, 100f), taken.map { it.right - it.left - 30f })
        // Cut after its symbol rather than whole before it, so they read as its own and stay in view with it.
        val cut = given(place(listOf(500f, 700f), listOf(300f, 50f), maxRows = 1, cuts = List(2) { 40f }))
        assertEquals(Slot(listOf(0), 0, 485f, 485f, 681f), cut[0])
    }

    @Test
    fun `a lone mark hours away keeps its own place and words, never chained into the count at now`() {
        // At 60 px an hour: a burst just before now, and two lone marks 5 and 4 hours before it.
        val xs = listOf(270f, 330f, 560f, 565f, 570f, 590f)
        val slots = given(place(xs, List(6) { 100f }, maxRows = 1, limit = 600f, cuts = List(6) { 40f }) { Words(120f, 80f, 30f) })
        assertEquals(listOf(listOf(0), listOf(1), listOf(2, 3, 4, 5)), slots.map { it.members })
        assertEquals(Slot(listOf(0), 0, 255f, 155f, 285f), slots[0], "its words before it")
        assertEquals(Slot(listOf(1), 0, 315f, 315f, 445f), slots[1], "its words after it")
        assertEquals(Slot(listOf(2, 3, 4, 5), 0, 570f, 450f, 600f, bare = 30f), slots[2], "the count at now, named")
        assertLaidOut(slots, 6, limit = 600f)
    }

    @Test
    fun `ten changes in an hour are a few marks at their times, never a column`() {
        // An older change, then three hours on, at 60 px an hour, ten changes 6 px apart.
        val xs = listOf(100f) + (0 until 10).map { 280f + it * 6f }
        val slots = given(place(xs, List(11) { 120f }, maxRows = 2))
        assertEquals(listOf(listOf(0), listOf(1, 2, 3), listOf(4), (5..9).toList(), listOf(10)), slots.map { it.members })
        assertEquals(Slot((5..9).toList(), 1, xs[9] - 15f, xs[9] - 15f, xs[9] + 15f + 40f, 10f), slots[3], "its newest's symbol, its words")
        assertEquals(Slot(listOf(4), 0, xs[4] - 15f, xs[4] - 15f, xs[4] + 15f), slots[2], "clear of the newest: its symbol alone")
        assertEquals(Slot(listOf(10), 0, xs[10] - 15f, xs[10] - 15f, xs[10] + 15f + 120f), slots[4], "the newest, its words whole")
        assertLaidOut(slots, 11)
        val one = given(place(xs, List(11) { 120f }, maxRows = 1))
        assertEquals(listOf(listOf(0), (1..4).toList(), (5..10).toList()), one.map { it.members }, "a row: the older one apart")
        assertEquals(11, place(xs, List(11) { 120f }).size, "uncapped: a mark each")
    }

    @Test
    fun `a count mark holds only changes close in time, at its newest's time, and always keeps its +4`() {
        // A steady stream every 10 px for 400 px, and marks strewn by a fixed sequence, in one row to three.
        var seed = 7L
        val strewn =
            (0 until 60)
                .map {
                    seed = (seed * 1_103_515_245L + 12_345L) % 2_147_483_648L
                    200f + (seed % 760L).toFloat()
                }.sorted()
        for (xs in listOf((0 until 40).map { 200f + it * 10f }, strewn)) {
            for (rows in 1..3) {
                val slots = place(xs, List(xs.size) { 120f }, maxRows = rows, cuts = List(xs.size) { 60f }) { Words(90f, 50f, 20f) }
                assertLaidOut(slots, xs.size)
                slots.filter { it.merged }.forEach { s ->
                    assertEquals(xs[s.newest] - 15f, s.at, "at its newest's time: $s")
                    assertTrue(s.right - s.left - 30f >= 20f, "its +4 kept: $s")
                    assertEquals(20f, s.bare)
                    s.members.forEach { m -> assertTrue(xs[m] - 15f + 2 * (30f + 4f) > s.left && xs[m] < s.right, "close: $m $s") }
                }
            }
        }
        // Two bursts an hour apart: two count marks, each at its own.
        val bursts = (0 until 5).map { 100f + it * 5f } + (0 until 5).map { 400f + it * 5f }
        val slots = given(place(bursts, List(10) { 100f }, maxRows = 1))
        assertEquals(listOf((0..4).toList(), (5..9).toList()), slots.map { it.members })
        assertEquals(listOf(105f, 405f), slots.map { it.at })
    }

    @Test
    fun `a count mark's words are the widest that fit after its symbol, else before it, and its +4 always`() {
        val after = place(listOf(890f, 895f), List(2) { 60f }, maxRows = 1, limit = 960f)
        assertEquals(Slot(listOf(0, 1), 0, 880f, 880f, 950f, 10f), after.single(), "after it")
        val before = place(listOf(900f, 905f, 910f), List(3) { 60f }, maxRows = 1, limit = 960f)
        assertEquals(Slot(listOf(0, 1, 2), 0, 895f, 855f, 925f, 10f), before.single(), "no room before now: before it")
        var given = emptyList<List<Int>>()
        val short =
            place(listOf(0f, 400f, 402f), List(3) { 60f }, maxRows = 1, limit = 450f) {
                given = given + listOf(it)
                Words(400f, 400f, 10f)
            }
        assertEquals(Slot(listOf(1, 2), 0, 387f, 387f, 427f, 10f), short.single { it.merged }, "its +4")
        assertEquals(listOf(1, 2), given.last(), "its members")
        val cut = place(listOf(100f, 105f), List(2) { 60f }, maxRows = 1, limit = 210f) { Words(400f, 50f, 10f) }
        assertEquals(Slot(listOf(0, 1), 0, 90f, 90f, 210f, 10f), cut.single(), "its name cut to the room")
        // With no room for its +4 on either side, it joins the mark after it.
        val joined = place(listOf(10f, 12f, 60f), List(3) { 0f }, maxRows = 1) { Words(40f, 40f, 20f) }
        assertEquals(Slot(listOf(0, 1, 2), 0, 45f, 45f, 115f, 20f), joined.single())
    }

    @Test
    fun `each lane gets the rows its marks need, and the busiest give way so a window of lanes fits`() {
        val fixed = List(4) { 30f }
        assertEquals(listOf(2, 0, 1, 2), TimelineAxis.rows(listOf(5, 0, 1, 2), fixed, cap = 2, pitch = 44f, room = 1_000f, window = 4))
        // 3 lanes on 230 px: 3 × 30 + rows × 44 must fit; 3 rows of 44 do.
        assertEquals(listOf(1, 1, 1), TimelineAxis.rows(listOf(3, 3, 3), fixed.take(3), cap = 3, pitch = 44f, room = 230f, window = 3))
        assertEquals(listOf(2, 1, 0), TimelineAxis.rows(listOf(3, 1, 0), fixed.take(3), cap = 3, pitch = 44f, room = 230f, window = 3))
        assertEquals(
            listOf(1, 1),
            TimelineAxis.rows(listOf(3, 3), fixed.take(2), cap = 3, pitch = 44f, room = 10f, window = 3),
            "one each at least",
        )
        assertEquals(
            listOf(1, 1, 1, 2),
            TimelineAxis.rows(listOf(2, 2, 2, 2), fixed, cap = 2, pitch = 44f, room = 200f, window = 2),
            "each window",
        )
        assertEquals(emptyList(), TimelineAxis.rows(emptyList(), emptyList(), cap = 2, pitch = 44f, room = 0f, window = 4))
        assertFailsWith<IllegalArgumentException> { TimelineAxis.rows(listOf(1), emptyList(), cap = 2, pitch = 1f, room = 1f, window = 1) }
    }

    @Test
    fun `a pinch zooms by how far the fingers part, within an hour and the 7 days`() {
        assertEquals(2 * hour, TimelineAxis.pinch(4 * hour, 2f))
        assertEquals(8 * hour, TimelineAxis.pinch(4 * hour, 0.5f))
        assertEquals(hour, TimelineAxis.pinch(90 * minute, 2f), "in all the way")
        assertEquals(40 * hour, TimelineAxis.pinch(20 * hour, 0.5f))
        assertEquals(week, TimelineAxis.pinch(5 * day, 0.5f), "out all the way")
        assertFailsWith<IllegalArgumentException> { TimelineAxis.pinch(hour, 0f) }
    }

    @Test
    fun `each mark's tap target is a gloved finger wide, split midway to a neighbour`() {
        val targets = TimelineAxis.targets(listOf(0f to 30f, 36f to 66f, 200f to 300f), least = 44f)
        assertEquals(listOf(-7f to 33f, 33f to 73f, 200f to 300f), targets)
        assertEquals(listOf(10f to 54f), TimelineAxis.targets(listOf(20f to 44f), least = 44f))
        assertEquals(emptyList(), TimelineAxis.targets(emptyList(), least = 44f))
    }

    @Test
    fun `folded lines never count toward the window, so a lane unfolded among them keeps its rows`() {
        // On its side: one lane with marks, 58 px besides its rows, among four folded lines of 115.
        val lines = List(4) { 115f }
        assertEquals(
            listOf(3, 0, 0, 0, 0),
            TimelineAxis.rows(listOf(5, 0, 0, 0, 0), listOf(58f) + lines, cap = 3, pitch = 115f, room = 600f, window = 3, peek = 84f),
        )
        assertEquals(
            listOf(0, 0, 3, 0, 0),
            TimelineAxis.rows(
                listOf(0, 0, 5, 0, 0),
                lines.take(2) + 58f + lines.take(2),
                cap = 3,
                pitch = 115f,
                room = 600f,
                window = 3,
                peek = 84f,
            ),
        )
        assertEquals(
            listOf(1, 0, 1, 0),
            TimelineAxis.rows(listOf(3, 0, 3, 0), listOf(58f, 115f, 58f, 115f), cap = 3, pitch = 115f, room = 600f, window = 3, peek = 84f),
            "the lines between two lanes with marks count",
        )
        assertEquals(List(3) { 0 }, TimelineAxis.rows(List(3) { 0 }, lines.take(3), cap = 3, pitch = 115f, room = 10f, window = 3))
    }

    @Test
    fun `where more lanes follow, the top of the next one peeks`() {
        val fixed = List(4) { 30f }
        assertEquals(listOf(1, 1, 1, 2), TimelineAxis.rows(listOf(2, 2, 2, 2), fixed, cap = 2, pitch = 44f, room = 300f, window = 3))
        assertEquals(
            listOf(1, 1, 1, 1),
            TimelineAxis.rows(listOf(2, 2, 2, 2), fixed, cap = 2, pitch = 44f, room = 300f, window = 3, peek = 50f),
        )
        assertEquals(
            listOf(1, 1, 2),
            TimelineAxis.rows(listOf(2, 2, 2), fixed.take(3), cap = 2, pitch = 44f, room = 300f, window = 3, peek = 100f),
            "no lane follows: no peek",
        )
    }

    @Test
    fun `the busiest lanes come first, those as busy in their own order`() {
        assertEquals(listOf(2, 0, 3, 1), TimelineLanes.order(listOf(3, 0, 5, 3)))
        assertEquals(emptyList(), TimelineLanes.order(emptyList()))
    }

    @Test
    fun `a count's face is its newest item not removed, a removal only where all were`() {
        val removed = setOf(3, 5)
        val files = setOf(4, 6)

        fun face(vararg members: Int) = TimelineLanes.face(members.toList(), { it in removed }, { it in files })
        assertEquals(2, face(1, 2, 3), "new arrivals and a removal, the newest: the newest arrival")
        assertEquals(2, face(2, 3, 4), "files' changes are never its face while it holds an item")
        assertEquals(5, face(3, 5), "all removed: the newest removal")
        assertEquals(5, face(3, 5, 6), "removals and files: the newest removal")
        assertEquals(6, face(4, 6), "files alone")
        assertEquals(1, face(1))
        assertFailsWith<IllegalArgumentException> { face() }
    }

    @Test
    fun `labels show first come, each whole in the view and clear of those shown`() {
        val spans = listOf(100f to 140f, 90f to 110f, 142f to 160f, 150f to 170f, 0f to 20f)
        assertEquals(listOf(true, false, false, true, true), TimelineAxis.shown(spans, gap = 4f))
        assertEquals(listOf(true, true), TimelineAxis.shown(listOf(0f to 10f, 10f to 20f), gap = 0f))
        assertEquals(
            listOf(false, true, false),
            TimelineAxis.shown(listOf(5f to 30f, 40f to 60f, 90f to 110f), gap = 4f, left = 10f, right = 100f),
            "never cut at an edge",
        )
    }

    @Test
    fun `the day change is always named, yesterday at the left edge and midnight's time, or today`() {
        // Yesterday's name 60 wide, today's 50, midnight's time 40; now's label 30, now at 1,000 and the end at 1,020.
        fun words(
            midnight: Float,
            left: Float = 100f,
            right: Float = 1_020f,
        ) = TimelineAxis.dayMarks(listOf(midnight), listOf(60f, 50f), 40f, 1_000f, 30f, 1_020f, left, right, pad = 8f, gap = 6f)

        fun marks(
            midnight: Float,
            left: Float = 100f,
            right: Float = 1_020f,
        ) = words(midnight, left, right).days
        assertEquals(AxisWords(985f, false, listOf(DayMark(108f, 0), DayMark(480f, null, 0))), words(500f), "now at the end")
        assertEquals(listOf(DayMark(108f, 0)), marks(800f, right = 700f), "midnight beyond the view")
        assertEquals(listOf(DayMark(104f, 0), DayMark(170f, null, 0)), marks(190f), "pushed out by midnight's time")
        assertEquals(listOf(DayMark(156f, 1, 0)), marks(150f), "no room for yesterday's name: today's after midnight")
        assertEquals(listOf(DayMark(906f, 1, 0)), marks(900f, left = 880f), "the view decides what of it shows")
        assertEquals(emptyList(), marks(100f), "today at the left edge")
        assertEquals(
            AxisWords(970f, true, listOf(DayMark(108f, 0))),
            words(990f),
            "just after midnight, its time would crowd now's: the end names today, ending at the axis's end",
        )
        assertEquals(AxisWords(968f, true, listOf(DayMark(108f, 0))), words(962f), "after its midnight where it fits")
        assertEquals(AxisWords(968f, true, emptyList()), words(962f, left = 900f), "no room for yesterday's either")
        assertEquals(
            AxisWords(985f, false, listOf(DayMark(108f, 0), DayMark(942f, null, 0))),
            words(962f, right = 1_000f),
            "now out of view",
        )
        assertEquals(
            AxisWords(985f, false, emptyList()),
            TimelineAxis.dayMarks(emptyList(), listOf(50f), 40f, 1_000f, 30f, 1_020f, 100f, 1_020f, 8f, 6f),
        )
        assertFailsWith<IllegalArgumentException> {
            TimelineAxis.dayMarks(listOf(500f), listOf(50f), 40f, 1_000f, 30f, 1_020f, 100f, 1_020f, 8f, 6f)
        }
    }

    @Test
    fun `days before yesterday are named after their midnights, the one in view at its left edge`() {
        // Midnights at 300, 600 and 900 begin Mon, Tue (yesterday) and today; the view's first day is Sun.
        val names = listOf(30f, 30f, 60f, 50f)

        fun words(
            left: Float,
            right: Float = left + 1_000f,
            time: Float? = 40f,
            midnights: List<Float> = listOf(300f, 600f, 900f),
        ) = TimelineAxis.dayMarks(midnights, names, time, 1_000f, 30f, 1_020f, left, right, pad = 8f, gap = 6f)

        fun marks(
            left: Float,
            right: Float = left + 1_000f,
        ) = words(left, right).days
        assertEquals(
            listOf(DayMark(108f, 0), DayMark(306f, 1, 0), DayMark(606f, 2, 1), DayMark(880f, null, 2)),
            marks(100f),
            "Sun at the left edge, Mon and yesterday after their midnights, today's midnight its time",
        )
        assertEquals(listOf(DayMark(258f, 0), DayMark(306f, 1, 0)), marks(250f, 500f), "pushed out by Mon's name")
        assertEquals(listOf(DayMark(306f, 1, 0), DayMark(606f, 2, 1), DayMark(880f, null, 2)), marks(280f), "no room: Mon names the change")
        assertEquals(listOf(DayMark(408f, 1), DayMark(606f, 2, 1), DayMark(880f, null, 2)), marks(400f), "Mon at the left edge")
        assertEquals(listOf(DayMark(708f, 2), DayMark(880f, null, 2)), marks(700f), "yesterday, then midnight's time")
    }

    @Test
    fun `zoomed out to days, the right end names today in place of now, so every day change is named`() {
        val names = listOf(30f, 30f, 60f, 50f)

        fun words(
            midnights: List<Float> = listOf(300f, 600f, 900f),
            right: Float = 1_020f,
        ) = TimelineAxis.dayMarks(midnights, names, null, 1_000f, 30f, 1_020f, 100f, right, pad = 8f, gap = 6f)
        assertEquals(
            AxisWords(906f, true, listOf(DayMark(108f, 0), DayMark(306f, 1, 0), DayMark(606f, 2, 1))),
            words(),
            "today after its midnight, and no now's label",
        )
        assertEquals(
            AxisWords(970f, true, listOf(DayMark(108f, 0), DayMark(306f, 1, 0), DayMark(606f, 2, 1))),
            words(listOf(300f, 600f, 990f)),
            "early in the day: ending at the axis's end",
        )
        assertEquals(
            AxisWords(985f, false, listOf(DayMark(108f, 0), DayMark(306f, 1, 0), DayMark(606f, 2, 1), DayMark(906f, 3, 2))),
            words(right = 950f),
            "the end out of view: today named as any day",
        )
    }

    @Test
    fun `a day is today, yesterday or further back, with its weekday`() {
        assertEquals(AxisDay(0, 6, 17), TimelineAxis.day(noon, noon, fixed(0)), "a Saturday, the 17th")
        assertEquals(AxisDay(0, 6, 17), TimelineAxis.day(noon - 12 * hour, noon, fixed(0)), "from midnight")
        assertEquals(AxisDay(1, 5, 16), TimelineAxis.day(noon - 12 * hour - 1, noon, fixed(0)), "Friday, yesterday")
        assertEquals(AxisDay(2, 4, 15), TimelineAxis.day(noon - 2 * day, noon, fixed(0)))
        assertEquals(AxisDay(6, 7, 11), TimelineAxis.day(noon - 6 * day, noon, fixed(0)), "a Sunday")
        assertEquals(AxisDay(5, 1, 12), TimelineAxis.day(noon - 5 * day, noon, fixed(0)), "a Monday")
        assertEquals(
            AxisDay(0, 7, 18),
            TimelineAxis.day(noon + 10 * hour, noon + 22 * hour, fixed(helsinki)),
            "01:00 Sunday in Helsinki",
        )
        assertEquals(AxisDay(1, 6, 17), TimelineAxis.day(noon + 10 * hour, noon + 22 * hour, fixed(0)), "still Saturday in UTC")
        assertEquals(listOf(6, 7, 1, 2, 3, 4, 5, 6), axis(noon).days.map { it.weekday }, "Saturday a week back to Saturday")
        assertEquals((7 downTo 0).toList(), axis(noon).days.map { it.back })
    }

    @Test
    fun `a day's date is the day of its month, across month ends and leap days`() {
        val dates = listOf("1970-01-01", "1969-12-31", "2000-02-29", "2024-02-29", "2024-03-01", "2026-10-24", "2026-12-31", "2100-03-01")
        for (date in dates) {
            val d = LocalDate.parse(date)
            assertEquals(d.dayOfMonth, TimelineAxis.dayOfMonth(d.toEpochDay()), date)
        }
        assertEquals(1, TimelineAxis.dayOfMonth(-719_468L)) // 0000-03-01, an era's first day
        assertEquals(29, TimelineAxis.dayOfMonth(-719_469L)) // 0000-02-29
        assertEquals(31, TimelineAxis.dayOfMonth(-719_529L)) // -0001-12-31: a year before 0 still counts a day, 1 to 31
    }

    @Test
    fun `zoomed out to days, a day crowded by the right end's words is named by its weekday, else its date`() {
        // Midnights begin Wed, Thu, Fri (yesterday) and today, 218 px a day; now at 870, ten pixels after today's midnight.
        // Each day's names: its name, its weekday, then its date.
        val names =
            listOf(
                listOf(62f, 45f), // Tue
                listOf(74f, 45f), // Wed
                listOf(63f, 45f), // Thu
                listOf(170f, 62f, 45f), // Yesterday, Fri, 23
                listOf(105f, 65f, 45f), // Today, Sat, 24
            )

        fun names(
            midnights: List<Float>,
            right: Float = 930f,
            time: Float? = null,
        ) = TimelineAxis.dayNames(midnights, names, 218f, time, 870f, 76f, 900f, 0f, right, pad = 8f, gap = 22f)
        val week = names(listOf(218f, 436f, 654f, 860f))
        assertTrue(week.words.today, "the right end names today")
        assertEquals(listOf(0, 0, 0, 1, 0), week.names, "Fri, as Yesterday would crowd Today at the end")
        assertTrue(week.shown.all { it }, "every day change named: ${week.words}")
        assertEquals(listOf(0, 1, 2), week.words.days.mapNotNull { it.midnight }, "Wed, Thu and Fri at their midnights")

        val late = names(listOf(218f, 436f, 700f, 860f))
        assertEquals(2, late.names[3], "23, as even Fri would crowd Today")
        assertTrue(late.shown.all { it })

        val none = names(listOf(218f, 436f, 770f, 860f))
        assertEquals(2, none.names[3], "no name left that fits: its date was tried last")
        assertFalse(none.words.days.any { it.day == 3 && none.shown[1 + none.words.days.indexOf(it)] })

        val hours = names(listOf(100f, 318f, 536f, 760f), time = 40f)
        assertFalse(hours.words.today, "today's midnight shows its time, clear of now's")
        assertEquals(listOf(0, 0, 0, 0, 0), hours.names, "Yesterday has room in its day")
        assertTrue(hours.shown.take(5).all { it })

        val back = names(listOf(218f, 436f, 654f, 860f), right = 800f)
        assertFalse(back.words.today, "the end out of view, so today's midnight too")
        assertEquals(listOf(false, true, true, true, true), back.shown, "now's words out of view; each day in it named")
        assertEquals(1, back.names[3], "Fri, as Yesterday would be cut at the view's edge")
        assertFailsWith<IllegalArgumentException> {
            TimelineAxis.dayNames(emptyList(), listOf(emptyList()), 218f, null, 870f, 76f, 900f, 0f, 930f, 8f, 22f)
        }
    }

    @Test
    fun `two days' names keep an em apart, else the day before is named by its weekday`() {
        // About 4 days upright, 218 px a day: Yesterday, 170 wide, starts 22 px after its midnight and ends 25 px
        // before Today, named at the axis's end; an em is 42 px.
        val names = listOf(listOf(62f, 45f), listOf(74f, 45f), listOf(63f, 45f), listOf(170f, 62f, 45f), listOf(105f, 65f, 45f))
        val midnights = listOf(142f, 360f, 578f, 796f)

        fun named(clear: Float) = TimelineAxis.dayNames(midnights, names, 218f, null, 880f, 76f, 900f, 0f, 930f, 8f, 22f, clear)
        val tight = named(22f)
        assertTrue(tight.words.today)
        assertEquals(0, tight.names[3], "25 px clear the gap's 22: Yesterday")
        val em = named(42f)
        assertEquals(listOf(0, 0, 0, 1, 0), em.names, "Fri, as Yesterday would come within an em of Today")
        assertTrue(em.shown.all { it }, "${em.words}")
        val fri = em.words.days.first { it.day == 3 }
        assertTrue(fri.left + 62f + 42f <= em.words.end, "an em clear of Today")
        assertEquals(TimelineAxis.dayNames(midnights, names, 218f, null, 880f, 76f, 900f, 0f, 930f, 8f, 22f), tight)
    }

    @Test
    fun `zoomed out to the week, each day keeps its weekday while it ends before the next day change`() {
        // 113 px a day: Mon and Wed, 72 and 75 wide, end 22 px after their midnights' and before the next; Today does not.
        val week = List(7) { 247f + 113f * it }
        val names =
            listOf(listOf(60f, 30f), listOf(63f, 30f), listOf(72f, 30f), listOf(59f, 30f), listOf(75f, 30f), listOf(65f, 30f)) +
                listOf(listOf(150f, 42f, 30f), listOf(105f, 65f, 30f))
        val words = TimelineAxis.dayNames(week, names, 113f, null, 1_000f, 76f, 1_040f, 0f, 1_040f, pad = 8f, gap = 22f)
        assertEquals(listOf(0, 0, 0, 0, 0, 0, 1, 1), words.names, "every weekday; Fri for Yesterday and Sat for Today")
        assertTrue(words.shown.all { it }, "${words.words}")
        val em = TimelineAxis.dayNames(week, names, 113f, null, 1_000f, 76f, 1_040f, 0f, 1_040f, pad = 8f, gap = 22f, clear = 42f)
        assertEquals(words, em, "weekdays less than an em apart keep their names: each day change's rhythm sets them apart")
        // In Finnish, Eilen, 85 wide, would end 28 px before la, today's at the end: it takes its weekday, pe.
        val finnish = names.dropLast(2) + listOf(listOf(85f, 30f, 30f), listOf(30f, 30f))
        val fi = TimelineAxis.dayNames(week, finnish, 113f, null, 1_000f, 76f, 1_040f, 0f, 1_040f, 8f, 22f, 38f)
        assertEquals(1, fi.names[6], "pe, not Eilen")
        assertTrue(fi.shown.all { it }, "${fi.words}")
        assertEquals(0, TimelineAxis.dayNames(week, finnish, 113f, null, 1_000f, 76f, 1_040f, 0f, 1_040f, 8f, 22f).names[6])
    }

    @Test
    fun `words name a day by nothing today, yesterday, its weekday, and a week back as last week's`() {
        assertEquals(DayWord.NONE, AxisDay(0, 5).word())
        assertEquals(DayWord.TODAY, AxisDay(0, 5).word(today = true))
        assertEquals(DayWord.YESTERDAY, AxisDay(1, 4).word(today = true))
        assertEquals(DayWord.WEEKDAY, AxisDay(2, 3).word())
        assertEquals(DayWord.WEEKDAY, AxisDay(6, 6).word())
        assertEquals(DayWord.LAST_WEEKDAY, AxisDay(7, 5).word(), "a Friday a week back, on a Friday: never today's name")
    }

    @Test
    fun `a span names its end's day only on another day, today's too`() {
        val wed = AxisDay(2, 3)
        assertEquals(DayWord.WEEKDAY to DayWord.TODAY, TimelineAxis.spanWords(wed, AxisDay(0, 5)), "Wed 0932 – today 1527")
        assertEquals(DayWord.WEEKDAY to DayWord.NONE, TimelineAxis.spanWords(wed, wed), "Wed 0932–0950")
        assertEquals(DayWord.NONE to DayWord.NONE, TimelineAxis.spanWords(AxisDay(0, 5), AxisDay(0, 5)), "1449–1456")
        assertEquals(DayWord.YESTERDAY to DayWord.TODAY, TimelineAxis.spanWords(AxisDay(1, 4), AxisDay(0, 5)))
        assertEquals(DayWord.LAST_WEEKDAY to DayWord.YESTERDAY, TimelineAxis.spanWords(AxisDay(7, 5), AxisDay(1, 4)))
    }

    @Test
    fun `a folded lane's strip has a tick at each change, those that crowd one`() {
        val unread = listOf(false, true, false, false, false)
        val quiet = listOf(false, false, true, true, false)
        assertEquals(
            listOf(
                StripTick(9f, 11f, 1, unread = false, quiet = false),
                StripTick(19f, 25f, 2, unread = true, quiet = false),
                StripTick(49f, 53f, 2, unread = false, quiet = false),
            ),
            TimelineAxis.strip(listOf(10f, 20f, 24f, 50f, 52f), unread, quiet, width = 2f, gap = 3f),
        )
        assertEquals(listOf(StripTick(1f, 3f, 1, false, true)), TimelineAxis.strip(listOf(2f), listOf(false), listOf(true), 2f, 3f))
        assertEquals(emptyList(), TimelineAxis.strip(emptyList(), emptyList(), emptyList(), 2f, 3f))
        assertFailsWith<IllegalArgumentException> { TimelineAxis.strip(listOf(1f), emptyList(), emptyList(), 2f, 3f) }
    }

    @Test
    fun `a lane counts the changes in a span, a mark of three changes as three`() {
        val times = listOf(10L, 20L, 20L, 30L, 45L)
        val ones = List(5) { 1 }
        assertEquals(4, TimelineLanes.count(times, ones, 20, 45))
        assertEquals(5, TimelineLanes.count(times, ones, 0, 100))
        assertEquals(0, TimelineLanes.count(times, ones, 46, 100))
        assertEquals(2, TimelineLanes.count(times, ones, 20, 20), "both ends count")
        assertEquals(0, TimelineLanes.count(times, ones, 40, 30))
        assertEquals(0, TimelineLanes.count(emptyList(), emptyList(), 0, 100))
        assertEquals(1 + 3 + 1 + 5, TimelineLanes.count(times, listOf(1, 1, 3, 1, 5), 20, 45), "×3, and 5 files")
        assertEquals(1..3, TimelineLanes.within(times, 20, 30))
        assertTrue(TimelineLanes.within(times, 40, 30).isEmpty())
        assertTrue(TimelineLanes.within(times, 31, 44).isEmpty())
        assertFailsWith<IllegalArgumentException> { TimelineLanes.count(times, ones.drop(1), 0, 100) }
    }

    @Test
    fun `a mark at the view's edge shows whole, as its least, or not at all`() {
        assertEquals(Showing.WHOLE, TimelineAxis.showing(10f, 90f, 10f, 30f, viewLeft = 0f, viewRight = 100f))
        assertEquals(Showing.LEAST, TimelineAxis.showing(10f, 120f, 10f, 30f, viewLeft = 0f, viewRight = 100f))
        assertEquals(Showing.LEAST, TimelineAxis.showing(-5f, 90f, 2f, 22f, viewLeft = 0f, viewRight = 100f))
        assertEquals(Showing.NONE, TimelineAxis.showing(-15f, 90f, -10f, 10f, viewLeft = 0f, viewRight = 100f))
    }

    @Test
    fun `a mark's least is its symbol, and a count mark's +4 on the side of its words`() {
        assertEquals(100f to 130f, Slot(listOf(0), 0, 100f, 100f, 200f).least(30f), "a mark alone: its symbol")
        assertEquals(100f to 150f, Slot(listOf(0, 1), 0, 100f, 100f, 200f, bare = 20f).least(30f), "its +4 after it")
        assertEquals(80f to 130f, Slot(listOf(0, 1), 0, 100f, 20f, 130f, bare = 20f).least(30f), "its +4 before it")
    }

    @Test
    fun `a lane is seen once enough of it is on screen`() {
        assertTrue(TimelineAxis.seen(top = 0f, bottom = 200f, viewTop = 0f, viewBottom = 500f, need = 60f))
        assertTrue(TimelineAxis.seen(top = 450f, bottom = 650f, viewTop = 0f, viewBottom = 500f, need = 50f), "its first row")
        assertFalse(TimelineAxis.seen(top = 470f, bottom = 650f, viewTop = 0f, viewBottom = 500f, need = 50f), "its name alone")
        assertTrue(TimelineAxis.seen(top = 470f, bottom = 500f, viewTop = 0f, viewBottom = 500f, need = 50f), "a thin lane, whole")
        assertFalse(TimelineAxis.seen(top = 600f, bottom = 700f, viewTop = 0f, viewBottom = 500f, need = 50f))
    }

    @Test
    fun `a feed's lane holds its entries and an hour's files as one mark, oldest first`() {
        val files = listOf(noon - 40 * minute, noon - 50 * minute, noon - 8 * day)
        val t =
            FeedTimeline(
                listOf(
                    row("u2", noon - 10 * minute),
                    row("u1", noon - 20 * minute, ContentKind.REMOVED),
                    row("u1", noon - 6 * day),
                ),
                emptySet(),
                noon,
                noon - week,
                files,
            )
        val marks = TimelineLanes.feed(t, fixed(0), noon)
        assertEquals(listOf(noon - 6 * day, noon - 40 * minute, noon - 20 * minute, noon - 10 * minute), marks.map { it.at })
        assertEquals(listOf(EntryKind.NEW, null, EntryKind.REMOVED, EntryKind.NEW), marks.map { it.entry?.kind })
        assertEquals(2, marks[1].files, "none over 7 days old")
        assertEquals("FeedMark(null, 2)", marks[1].toString(), "no uid or name")
        assertEquals(emptyList(), TimelineLanes.feed(FeedTimeline(emptyList(), emptySet(), noon, noon), fixed(0), noon))
    }

    @Test
    fun `a feed's lane leaves out the carriers`() {
        val t = FeedTimeline(listOf(row("u2", noon - 10 * minute), row("odmain-ans-r1", noon - 20 * minute)), emptySet(), noon, noon - week)
        val marks = TimelineLanes.feed(t, fixed(0), noon) { it == "odmain-ans-r1" }
        assertEquals(listOf("u2"), marks.mapNotNull { it.entry }.map { it.row.change.uid })
        assertEquals(2, TimelineLanes.feed(t, fixed(0), noon).size, "told of none, each change is a mark")
    }

    @Test
    fun `the Direct lane is the seen log's last 7 days, with what it cannot know`() {
        val now = noon + 2 * hour
        val log = SeenLog(since = now - 8 * day)
        log.arrived(SeenKind.NEW, "u0", null, null, null, unread = false, now = now - week - 1)
        log.arrived(SeenKind.NEW, "u2", "a-h-G", "BMP-2", null, unread = false, now = now - 6 * day)
        log.arrived(SeenKind.NEW, "u1", "a-h-G", "T-72", null, unread = true, now = noon)
        log.gap(now - week - 2 * hour, now - week - hour, GapKind.OFFLINE)
        log.gap(now - week - hour, now - week + hour, GapKind.OFFLINE)
        log.gap(noon + 10 * minute, noon + 20 * minute, GapKind.ATAK_OFF)
        assertEquals(listOf("u2", "u1"), TimelineLanes.direct(log, now).map { it.uid }, "u0 is over 7 days old")
        assertEquals(
            listOf(
                Unseen(now - week, now - week + hour, GapKind.OFFLINE),
                Unseen(noon + 10 * minute, noon + 20 * minute, GapKind.ATAK_OFF),
            ),
            TimelineLanes.unseen(log, now),
            "a gap begun before the 7 days shows from their start; watching for longer, no span before",
        )
        val first = SeenLog(since = noon)
        assertEquals(listOf(Unseen(now - week, noon)), TimelineLanes.unseen(first, now), "before it began to watch")
        assertEquals(emptyList(), TimelineLanes.direct(first, now))
    }

    @Test
    fun `Direct's gaps close together are one span, and a short one is left off`() {
        val now = noon + 2 * hour
        val log = SeenLog(since = now - 8 * day)
        log.gap(noon - 60 * minute, noon - 58 * minute, GapKind.ATAK_OFF) // a quick restart, alone
        log.gap(noon - 30 * minute, noon - 27 * minute, GapKind.ATAK_OFF)
        log.gap(noon - 22 * minute, noon - 20 * minute, GapKind.OFFLINE) // 5 min after: joined
        log.arrived(SeenKind.NEW, "u1", "a-h-G", "T-72", null, unread = false, now = noon - 15 * minute)
        log.gap(noon - 14 * minute, noon - 12 * minute, GapKind.ATAK_OFF) // something was seen between: apart
        val min = TimelineLanes.MIN_UNSEEN_MS
        val join = TimelineLanes.JOIN_UNSEEN_MS
        assertEquals(listOf(Unseen(noon - 30 * minute, noon - 20 * minute, GapKind.OFFLINE)), TimelineLanes.unseen(log, now, min, join))
        assertEquals(4, TimelineLanes.unseen(log, now).size, "unjoined, all")
    }

    @Test
    fun `Timeline history bounds the axis, its zoom and every lane`() {
        val three = TimelineHistory.THREE_DAYS.ms
        val axis = TimelineAxis(noon, fixed(0), hourPx = 60f, lead = 10f, trail = 20f, window = three)
        assertEquals(noon - three, axis.from)
        assertEquals(10f + 72 * 60f + 20f, axis.width)
        assertEquals(3, axis.midnights.size, "its days alone")
        assertEquals(three, TimelineAxis.zoom(2 * day, inward = false, max = three), "out all the way: 3 days")
        assertEquals(day, TimelineAxis.zoom(day, inward = false, max = day), "24 hours: never past them")
        assertEquals(three, TimelineAxis.pinch(2 * day, 0.25f, max = three))
        val t =
            FeedTimeline(
                listOf(row("u2", noon - hour), row("u1", noon - 2 * day), row("u0", noon - 5 * day)),
                emptySet(),
                noon,
                noon - week,
                listOf(noon - 4 * day),
            )
        assertEquals(listOf(noon - 2 * day, noon - hour), TimelineLanes.feed(t, fixed(0), noon, three).map { it.at })
        assertEquals(
            EntryKind.NEW,
            TimelineLanes
                .feed(t, fixed(0), noon, three)
                .first()
                .entry
                ?.kind,
            "new where the window first holds it",
        )
        val log = SeenLog(since = noon - 8 * day)
        log.arrived(SeenKind.NEW, "u1", "a-h-G", "T-72", null, unread = false, now = noon - 2 * day)
        log.arrived(SeenKind.NEW, "u2", "a-h-G", "BMP-2", null, unread = false, now = noon - hour)
        log.gap(noon - 5 * day, noon - 4 * day, GapKind.OFFLINE)
        assertEquals(listOf("u2"), TimelineLanes.direct(log, noon, day).map { it.uid })
        assertEquals(emptyList(), TimelineLanes.unseen(log, noon, window = three), "a gap before the 3 days is not theirs")
        assertEquals(listOf(Unseen(noon - day, noon)), TimelineLanes.unseen(SeenLog(since = noon), noon, window = day))
    }

    @Test
    fun `a lane's newest change is how a built sheet sees one arrive, and an older read is none`() {
        val recon = ListedFeed("tak:8089:ssl", "RECON", "00000000-0000-0000-0000-000000000001")
        val plan = ListedFeed("tak:8089:ssl", "PLAN", "00000000-0000-0000-0000-000000000002")
        val timeline = FeedTimeline(listOf(row("u1", noon - hour)), emptySet(), noon, noon - day, listOf(noon - 2 * hour))
        val built = listOf(FeedState(recon, timeline), FeedState(plan))
        val froms = built.associate { it.feed.guid to it.timeline?.from }
        val log = SeenLog(since = noon - week)

        fun newest(
            first: FeedTimeline?,
            second: FeedTimeline? = null,
            from: Map<String, Long?> = froms,
        ) = TimelineLanes.newest(listOf(FeedState(recon, first), FeedState(plan, second)), from, log)

        val kept = TimelineLanes.newest(built, froms, log)
        assertEquals(listOf(noon - hour, null, null), kept, "my feeds' in their order, then Direct's")
        assertEquals(listOf<Long?>(null), TimelineLanes.newest(emptyList(), emptyMap(), log), "Direct's, with no feed")

        assertEquals(listOf(noon - minute, null, null), newest(timeline.copy(rows = listOf(row("u2", noon - minute)) + timeline.rows)))
        assertEquals(listOf(noon - 5 * minute, null, null), newest(timeline.copy(files = listOf(noon - 5 * minute) + timeline.files)))
        val first = FeedTimeline(listOf(row("u3", noon - 3 * hour)), emptySet(), noon, noon - day)
        assertEquals(listOf(noon - hour, noon - 3 * hour, null), newest(timeline, first), "a feed's first read")

        val older = timeline.copy(rows = timeline.rows + row("u0", noon - 2 * day), from = noon - 3 * day)
        assertEquals(kept, newest(older), "an older read brings none")
        val bare = FeedTimeline(emptyList(), emptySet(), noon, noon - day)
        val bareFroms = mapOf(recon.guid to bare.from, plan.guid to null)
        val readBack = bare.copy(rows = listOf(row("u0", noon - 2 * day)), from = noon - 3 * day)
        assertEquals(listOf<Long?>(null, null, null), newest(bare, null, bareFroms))
        assertEquals(listOf<Long?>(null, null, null), newest(readBack, null, bareFroms), "nor into a lane with no change")

        log.arrived(SeenKind.NEW, "u9", "a-h-G", "T-72", null, unread = true, now = noon - 10 * minute)
        assertEquals(listOf(noon - hour, null, noon - 10 * minute), TimelineLanes.newest(built, froms, log), "Direct's newest")
        log.arrived(SeenKind.CHANGED, "u8", "a-h-G", "BMP-2", null, unread = true, now = noon - 20 * minute)
        assertEquals(listOf(noon - hour, null, noon - 10 * minute), TimelineLanes.newest(built, froms, log), "not the last logged")
    }
}
