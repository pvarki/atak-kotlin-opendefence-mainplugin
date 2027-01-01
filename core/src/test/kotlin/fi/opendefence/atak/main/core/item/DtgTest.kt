package fi.opendefence.atak.main.core.item

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DtgTest {
    private val hour = 3_600_000L
    private val winter = 1_798_633_800_000L // 2026-12-30T12:30Z

    @Test
    fun `the DTG is the phone's local time with its zone letter, at the offset of that instant`() {
        assertEquals("301430BDEC2026", dtgOf(winter, 2 * hour), "Finland winter") // pragma: allowlist secret
        assertEquals("161605COCT2026", dtgOf(1_792_155_900_000L, 3 * hour), "Finland summer")
        assertEquals("301230ZDEC2026", dtgOf(winter, 0))
        assertEquals("301130NDEC2026", dtgOf(winter, -hour))
        assertEquals("300730RDEC2026", dtgOf(winter, -5 * hour))
        assertEquals("300030YDEC2026", dtgOf(winter, -12 * hour))
        assertEquals("302130IDEC2026", dtgOf(winter, 9 * hour))
        assertEquals("302230KDEC2026", dtgOf(winter, 10 * hour), "no J")
        assertEquals("310030MDEC2026", dtgOf(winter, 12 * hour), "the next day")
        assertEquals("301430BDEC2026", dtgOf(1_798_633_859_000L, 2 * hour), "seconds are cut, not rounded") // pragma: allowlist secret
        assertEquals("312359BDEC2026", dtgOf(1_798_754_399_999L, 2 * hour), "the last ms of the year, local") // pragma: allowlist secret
        assertEquals("010000BJAN2027", dtgOf(1_798_754_400_000L, 2 * hour), "local midnight, UTC still December")
        assertEquals("291000BFEB2028", dtgOf(1_835_424_000_000L, 2 * hour), "a future leap day")
    }

    @Test
    fun `an offset no zone letter names gives UTC and Z`() {
        assertEquals("301230ZDEC2026", dtgOf(winter, 19_800_000L), "+5:30")
        assertEquals("301230ZDEC2026", dtgOf(winter, 13 * hour), "+13")
        assertEquals("301230ZDEC2026", dtgOf(winter, 14 * hour), "+14")
        assertEquals("301230ZDEC2026", dtgOf(winter, -13 * hour), "-13")
        assertEquals("301230ZDEC2026", dtgOf(winter, Long.MAX_VALUE), "no overflow")
        assertEquals("301230ZDEC2026", dtgOf(winter, Long.MIN_VALUE))
        assertEquals("301230ZDEC2026", dtgOf(winter, 12 * hour + 1), "not whole hours")
    }

    @Test
    fun `the night the clock goes back reads the same twice, and the zone letter tells them apart`() {
        assertEquals("250330COCT2026", dtgOf(1_792_888_200_000L, 3 * hour), "before")
        assertEquals("250330BOCT2026", dtgOf(1_792_891_800_000L, 2 * hour), "after")
    }

    @Test
    fun `any time formats, kept within the years 0 to 9999`() {
        assertEquals("010000ZJAN0000", dtgOf(Long.MIN_VALUE, 0))
        assertEquals("010200BJAN0000", dtgOf(Long.MIN_VALUE, 2 * hour))
        assertEquals("312359ZDEC9999", dtgOf(Long.MAX_VALUE, 0))
        assertEquals("312359BDEC9999", dtgOf(Long.MAX_VALUE, 2 * hour))
        assertEquals("010000ZJAN0000", dtgOf(-62_167_219_200_000L, 0), "year 0, first ms")
        assertEquals("010000ZJAN0000", dtgOf(-62_167_219_200_001L, 0), "year -1, last ms")
        assertEquals("312359ZDEC9999", dtgOf(253_402_300_740_000L, 0), "9999-12-31T23:59Z")
    }

    @Test
    fun `every DTG is 14 characters and reads back, whatever the offset`() {
        val times = listOf(Long.MIN_VALUE, -1L, 0L, winter, Long.MAX_VALUE)
        for (quarter in -48..56) {
            for (time in times) {
                val text = dtgOf(time, quarter * 900_000L)
                assertEquals(14, text.length, text)
                assertTrue(DTG.matches(text), text)
                assertFalse(text[6] == 'J', "no zone letter J: $text")
            }
        }
    }

    @Test
    fun `civil is the Gregorian date as year, month and day, from year 0 to 9999`() {
        val first = LocalDate.of(0, 1, 1).toEpochDay()
        val last = LocalDate.of(9999, 12, 31).toEpochDay()
        var day = first
        while (day <= last) {
            val date = LocalDate.ofEpochDay(day)
            val expected = date.year * 10_000L + date.monthValue * 100 + date.dayOfMonth
            assertEquals(expected, civil(day), date.toString())
            day++
        }
        assertEquals(-8_769L, civil(-719_529L), "-0001-12-31")
        assertEquals(19_700_101L, civil(0))
    }

    private val finland: (Long) -> Long = { 2 * hour }

    @Test
    fun `a time today is its HHMM, any other day its DTG`() {
        val now = 1_798_624_800_000L // 2026-12-30 1200 local
        assertEquals("0000", shownAt(1_798_581_600_000L, now, finland), "today 0000")
        assertEquals("1209", shownAt(1_798_625_340_000L, now, finland))
        assertEquals("2359", shownAt(1_798_667_940_000L, now, finland), "today 2359")
        assertEquals("292359BDEC2026", shownAt(1_798_581_540_000L, now, finland), "yesterday 2359") // pragma: allowlist secret
        assertEquals("310000BDEC2026", shownAt(1_798_668_000_000L, now, finland), "tomorrow 0000")
        assertEquals("010200BJAN0000", shownAt(Long.MIN_VALUE, now, finland), "clamped")
        assertEquals("312359BDEC9999", shownAt(Long.MAX_VALUE, now, finland), "clamped")
    }

    @Test
    fun `a narrow place gets HHMM whole, and another day's DTG in two lines, split after its zone letter`() {
        val now = 1_798_624_800_000L // 2026-12-30 1200 local
        assertEquals(listOf("1209"), shownLinesAt(1_798_625_340_000L, now, finland), "today")
        assertEquals(listOf("291842B", "DEC2026"), shownLinesAt(1_798_562_520_000L, now, finland), "an earlier day")
        assertEquals(listOf("310000B", "DEC2026"), shownLinesAt(1_798_668_000_000L, now, finland), "a later day")
        assertEquals(listOf("010200B", "JAN0000"), shownLinesAt(Long.MIN_VALUE, now, finland), "clamped")
        assertEquals(listOf("291642Z", "DEC2026"), shownLinesAt(1_798_562_520_000L, now) { 0L }, "UTC")
        val summer = 1_792_155_900_000L
        assertEquals(listOf("161605C", "OCT2026"), shownLinesAt(summer, summer + 24 * hour) { 3 * hour }, "Finland summer")
        listOf(1_798_562_520_000L, Long.MIN_VALUE, Long.MAX_VALUE).forEach {
            assertEquals(shownAt(it, now, finland), shownLinesAt(it, now, finland).joinToString(""), "nothing is lost")
        }
    }

    @Test
    fun `a clock time is its HHMM, whatever the day`() {
        assertEquals("0000", clockAt(1_798_581_600_000L, finland))
        assertEquals("2359", clockAt(1_798_581_540_000L, finland), "the day before")
        assertEquals("1449", clockAt(1_798_634_940_000L, finland))
        assertEquals("0200", clockAt(Long.MIN_VALUE, finland), "clamped")
        assertEquals("2300", clockAt(1_798_565_400_000L, { 19_800_000L }), "+5:30, local")
    }

    @Test
    fun `a clock span is two times, one within a minute, two where the clock went back`() {
        val back = 1_792_890_000_000L
        val helsinki: (Long) -> Long = { t -> if (t < back) 3 * hour else 2 * hour }
        assertEquals("1449–1456", clockSpanAt(1_798_634_940_000L, 1_798_635_360_000L, finland))
        assertEquals("1449", clockSpanAt(1_798_634_940_000L, 1_798_634_970_000L, finland), "within a minute")
        assertEquals("0330–0330", clockSpanAt(1_792_888_200_000L, 1_792_891_800_000L, helsinki), "an hour apart")
    }

    @Test
    fun `the day is the phone's local one, where the offset is not whole hours too`() {
        val india: (Long) -> Long = { 19_800_000L }
        val now = 1_798_572_600_000L // local 2026-12-30 0100, UTC still the 29th
        assertEquals("0030", shownAt(1_798_570_800_000L, now, india))
        assertEquals("291730ZDEC2026", shownAt(1_798_565_400_000L, now, india), "yesterday 2300 local, written in UTC")
    }

    @Test
    fun `across the night the clock goes back, a time is today by the offset at its own instant`() {
        val back = 1_792_890_000_000L
        val helsinki: (Long) -> Long = { t -> if (t < back) 3 * hour else 2 * hour }
        val now = 1_792_926_000_000L // 2026-10-25 1300 local at +2
        assertEquals("0330", shownAt(1_792_888_200_000L, now, helsinki), "0330 at +3")
        assertEquals("0330", shownAt(1_792_891_800_000L, now, helsinki), "0330 at +2")
        assertEquals("242330COCT2026", shownAt(1_792_873_800_000L, now, helsinki), "the day before")
    }

    @Test
    fun `a span within today is two times, within another day its start in full, across midnight both in full`() {
        val now = 1_798_639_200_000L // 2026-12-30 1600 local
        assertEquals("1449–1456", spanAt(1_798_634_940_000L, 1_798_635_360_000L, now, finland))
        assertEquals("1449", spanAt(1_798_634_940_000L, 1_798_634_970_000L, now, finland), "within a minute")
        assertEquals("282310BDEC2026–2340", spanAt(1_798_492_200_000L, 1_798_494_000_000L, now, finland))
        val minute = spanAt(1_798_492_200_000L, 1_798_492_230_000L, now, finland)
        assertEquals("282310BDEC2026", minute, "within a minute") // pragma: allowlist secret
        assertEquals("250932BDEC2026–301527BDEC2026", spanAt(1_798_183_920_000L, 1_798_637_220_000L, now, finland), "to today")
        assertEquals("292300BDEC2026–300030BDEC2026", spanAt(1_798_578_000_000L, 1_798_583_400_000L, now, finland), "to today")
        assertEquals("301449BDEC2026–310000BDEC2026", spanAt(1_798_634_940_000L, 1_798_668_000_000L, now, finland), "into tomorrow")
    }

    @Test
    fun `a span over the hour the clock goes back is a span, though both ends read 0330`() {
        val back = 1_792_890_000_000L
        val helsinki: (Long) -> Long = { t -> if (t < back) 3 * hour else 2 * hour }
        val today = 1_792_926_000_000L // 2026-10-25 1300 local at +2
        val later = 1_793_008_800_000L // 2026-10-26 1200 local
        val first = 1_792_888_200_000L // 0330 at +3
        val second = 1_792_891_800_000L // 0330 at +2
        assertEquals("0330–0330", spanAt(first, second, today, helsinki))
        assertEquals("0330", spanAt(first, first + 30_000L, today, helsinki), "within a minute")
        assertEquals("250330COCT2026–250330BOCT2026", spanAt(first, second, later, helsinki))
        assertEquals("250230COCT2026–250330BOCT2026", spanAt(1_792_884_600_000L, second, later, helsinki))
    }

    @Test
    fun `a span within a day where the offset is not whole hours keeps one clock, UTC`() {
        val india: (Long) -> Long = { 19_800_000L }
        val now = 1_798_639_200_000L
        // 2110 to 2140 UTC on the 28th is 0240 to 0310 local on the 29th: the DTG says UTC, so does its end.
        assertEquals("282110ZDEC2026–2140", spanAt(1_798_492_200_000L, 1_798_494_000_000L, now, india))
    }

    @Test
    fun `a day is named by its date, DDMONYYYY`() {
        assertEquals("28DEC2026", dateOf(20_815L))
        assertEquals("01JAN1970", dateOf(0))
        assertEquals("29FEB2028", dateOf(21_243L))
        assertEquals("01JAN0000", dateOf(Long.MIN_VALUE))
        assertEquals("31DEC9999", dateOf(Long.MAX_VALUE))
    }
}
