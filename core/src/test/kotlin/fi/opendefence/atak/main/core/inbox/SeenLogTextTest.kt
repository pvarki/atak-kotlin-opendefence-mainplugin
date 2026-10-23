package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SeenLogTextTest {
    private val now = 1_800_000_000_000L
    private val minute = 60_000L
    private val good = "${now - 5}|C|3|0|odmain-1|a-h-G|T-72|CP-1"

    private fun parse(vararg lines: String) =
        SeenLogText.parse((listOf("odmain-seen|1|${now - 9}|${now - 9}") + lines).joinToString("\n"), now)

    @Test
    fun `the log goes out as text and comes back the same`() {
        val log = SeenLog(now - 10 * minute)
        log.gap(now - 9 * minute, now - 7 * minute, GapKind.OFFLINE)
        log.arrived(SeenKind.NEW, "u1", "a-h-G", "T-72", "CP-1", unread = true, now = now - 2)
        log.arrived(SeenKind.REMOVED, "u2", null, null, null, unread = false, now = now - 1)
        val text = SeenLogText.format(log, now)
        assertEquals(
            "odmain-seen|1|$now|${now - 10 * minute}\nG|${now - 9 * minute}|${now - 7 * minute}|O\n" +
                "${now - 2}|N|1|0|u1|a-h-G|T-72|CP-1\n${now - 1}|R|1|1|u2|||",
            text,
        )
        val back = SeenLogText.parse(text, now + 5)
        assertEquals(log.entries, back.value.entries)
        assertEquals(log.gaps, back.value.gaps, "off for 5 ms: no gap")
        assertEquals(now - 10 * minute, back.value.since)
        assertEquals(0, back.skipped)
        assertEquals(now, back.value.savedAt)
        assertNull(log.savedAt, "a log never read back")
        assertEquals(
            SeenEntry(now - 5, SeenKind.CHANGED, "odmain-1", "a-h-G", "T-72", "CP-1", false, 3),
            parse(good).value.entries.single(),
        )
    }

    @Test
    fun `read back, it watches from its own start, at most 7 days back, and ODMain was off from its save`() {
        val saved = now - 10 * minute
        val back = SeenLogText.parse("odmain-seen|1|$saved|${now - 2 * 60 * minute}", now).value
        assertEquals(now - 2 * 60 * minute, back.since)
        assertEquals(listOf(SeenGap(saved, now, GapKind.ATAK_OFF)), back.gaps)
        assertEquals(now - SeenLog.KEEP_MS, SeenLogText.parse("odmain-seen|1|$saved|0", now).value.since, "7 days at most")
        assertEquals(saved, SeenLogText.parse("odmain-seen|1|$saved|$now", now).value.since, "never after its save")
        val days = SeenLogText.parse("odmain-seen|1|${now - 3 * 24 * 60 * minute}|0", now).value
        assertEquals(listOf(SeenGap(now - 3 * 24 * 60 * minute, now, GapKind.ATAK_OFF)), days.gaps, "off for 3 days")
        val stale = SeenLogText.parse("odmain-seen|1|${now - SeenLog.KEEP_MS - 1}|0", now).value
        assertEquals(now, stale.since, "written over 7 days ago: as a first run")
        assertEquals(emptyList(), stale.gaps)
        assertEquals(now, SeenLogText.parse(null, now).value.since)
    }

    @Test
    fun `an entry stamped after a clock set back is written as now`() {
        val log = SeenLog()
        log.arrived(SeenKind.NEW, "u1", null, null, null, unread = true, now = now + 60_000)
        assertEquals(
            now,
            SeenLogText
                .parse(SeenLogText.format(log, now), now)
                .value.entries
                .single()
                .at,
        )
    }

    @Test
    fun `a line not exactly as format writes it is left out and counted`() {
        val bad =
            listOf(
                "${now - 5}|C|3|0|odmain-1|a-h-G|T-72",
                "$good|",
                "0${now - 5}|C|3|0|odmain-1|a-h-G|T-72|CP-1",
                "-5|C|3|0|odmain-1|a-h-G|T-72|CP-1",
                "${now - 5}٣|C|3|0|odmain-1|a-h-G|T-72|CP-1",
                "${now - 5}|X|3|0|odmain-1|a-h-G|T-72|CP-1",
                "${now - 5}|C|0|0|odmain-1|a-h-G|T-72|CP-1",
                "${now - 5}|C|03|0|odmain-1|a-h-G|T-72|CP-1",
                "${now - 5}|C|10000|0|odmain-1|a-h-G|T-72|CP-1",
                "${now - 5}|C|3|2|odmain-1|a-h-G|T-72|CP-1",
                "${now - 5}|R|1|0|odmain-1|a-h-G|T-72|CP-1",
                "${now - 5}|C|3|0|odmain 1|a-h-G|T-72|CP-1",
                "${now - 5}|C|3|0||a-h-G|T-72|CP-1",
                "${now - 5}|C|3|0|odmain-1|a h G|T-72|CP-1",
                "${now - 5}|C|3|0|odmain-1|a-h-G|T‮72|CP-1",
                "${now - 5}|C|3|0|odmain-1|a-h-G|${"A".repeat(25)}|CP-1",
                "${now - 5}|C|3|0|odmain-1|a-h-G|T-72|CP 1",
                "${now - 5}|C|3|0|odmain-1|a-h-G|T-72| ",
                "G|${now - 2 * minute}|${now - minute}",
                "G|${now - 2 * minute}|${now - minute}|O|",
                "g|${now - 2 * minute}|${now - minute}|O",
                "G|0${now - 2 * minute}|${now - minute}|O",
                "G|${now - 2 * minute}|${now - minute}|X",
                "G|${now - 2 * minute}|${now - minute - 1}|A",
                "G|${now - minute}|${now - 2 * minute}|A",
            )
        bad.forEach { line ->
            val read = parse(good, line)
            assertEquals(1, read.value.entries.size, line)
            assertEquals(emptyList(), read.value.gaps, line)
            assertEquals(1, read.skipped, line)
        }
        assertEquals(
            listOf(SeenGap(now - 2 * minute, now - minute, GapKind.ATAK_OFF)),
            parse("G|${now - 2 * minute}|${now - minute}|A").value.gaps,
        )
    }

    @Test
    fun `entries dated after now or older than 7 days are dropped and counted`() {
        val day = now - SeenLog.KEEP_MS
        val read =
            parse(
                "${day - 1}|N|1|1|old|||",
                "$day|N|1|1|day|||",
                "${now + 1}|N|1|1|ahead|||",
                "G|${day - minute - 1}|${day - 1}|O",
                "G|${day - minute}|$day|O",
                "G|${now - minute}|${now + 1}|O",
            )
        assertEquals(listOf("day"), read.value.entries.map { it.uid })
        assertEquals(listOf(SeenGap(day - minute, day, GapKind.OFFLINE)), read.value.gaps, "a gap's end counts")
        assertEquals(4, read.skipped)
    }

    @Test
    fun `a wrong header refuses every line, and the caps hold`() {
        listOf(
            "odmain-seen|2|$now|$now",
            "odmain-seen|1|$now",
            "odmain-seen|1||",
            "odmain-seen|1|-1|$now",
            "odmain-seen|1|0$now|$now",
            "odmain-seen|1|$now|x",
            "odmain-seen|1|$now|$now|",
            "odmain-seen-1|$now|$now",
        ).forEach {
            val read = SeenLogText.parse("$it\n$good", now)
            assertEquals(2, read.skipped, it)
            assertNull(read.value.savedAt, it)
            assertEquals(now, read.value.since, "it watches from now: $it")
        }
        assertEquals(now, SeenLogText.parse("odmain-seen|1|${now + 1}|0", now).value.savedAt, "written no later than now")
        assertEquals(0, SeenLogText.parse(null, now).skipped)
        assertEquals(
            0,
            SeenLogText
                .parse("", now)
                .value.entries.size,
        )
        assertEquals(1, SeenLogText.parse("x".repeat(SeenLogText.MAX_TEXT + 1), now).skipped)
        val many = parse(*Array(SeenLog.MAX_ENTRIES + 5) { "${now - 10_000 + it}|N|1|1|u$it|||" })
        assertEquals(SeenLog.MAX_ENTRIES, many.value.entries.size)
        assertEquals(
            "u5",
            many.value.entries
                .first()
                .uid,
            "the newest kept",
        )
        assertEquals(5, many.skipped)
    }

    @Test
    fun `the longest log fits the text cap`() {
        val wide = "ａ".repeat(SeenLog.MAX_LABEL) // three UTF-8 bytes each
        val end = 999_999_999_999_999_999L
        val log = SeenLog(end)
        repeat(SeenLog.MAX_GAPS) { log.gap(100_000_000_000_000_000L, end, GapKind.OFFLINE) }
        repeat(SeenLog.MAX_ENTRIES) {
            val uid = it.toString().padStart(64, 'u')
            log.arrived(SeenKind.CHANGED, uid, "a".repeat(64), wide, wide, unread = true, now = end)
        }
        val text = SeenLogText.format(log, end)
        assertTrue(text.toByteArray(Charsets.UTF_8).size <= SeenLogText.MAX_TEXT)
        val back = SeenLogText.parse(text, end).value
        assertEquals(SeenLog.MAX_ENTRIES, back.entries.size)
        assertEquals(SeenLog.MAX_GAPS, back.gaps.size)
    }
}
