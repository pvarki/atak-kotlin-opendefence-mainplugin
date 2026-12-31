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
}
