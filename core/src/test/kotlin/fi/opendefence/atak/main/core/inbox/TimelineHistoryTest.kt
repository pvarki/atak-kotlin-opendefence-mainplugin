package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.FeedHistory
import kotlin.test.Test
import kotlin.test.assertEquals

class TimelineHistoryTest {
    @Test
    fun `24 hours, 3 days or 7 days, the longest the request bound`() {
        assertEquals(listOf(86_400L, 259_200L, 604_800L), TimelineHistory.entries.map { it.seconds })
        assertEquals(FeedHistory.MAX_SECAGO, TimelineHistory.entries.maxOf { it.seconds }, "the ceiling of every read")
        assertEquals(TimelineHistory.WEEK, TimelineHistory.DEFAULT)
        assertEquals(24 * 60 * 60_000L, TimelineHistory.DAY.ms)
    }

    @Test
    fun `a planted preference reads as 7 days unless it is exactly a choice`() {
        TimelineHistory.entries.forEach { assertEquals(it, TimelineHistory.parse(it.text), "read back as written") }
        listOf(null, "", " 72 ", "72\n", "0", "-24", "024", "48", "168.0", "1e3", "THREE_DAYS", "9".repeat(40)).forEach {
            assertEquals(TimelineHistory.WEEK, TimelineHistory.parse(it), "$it")
        }
    }
}
