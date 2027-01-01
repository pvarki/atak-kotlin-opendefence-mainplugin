package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerTest {
    private val minute = 60_000L
    private val now = 29_000_000 * minute

    @Test
    fun `a read report stays read whatever its time, until it changes materially`() {
        val read = ReadSet()
        assertFalse("u1" in read)
        read.add("u1", now)
        assertTrue("u1" in read)
        read.add("u1", now - 30 * minute)
        assertEquals("u1|29000000", read.format(), "an older read never undoes a newer one")
        read.forget("u1")
        assertFalse("u1" in read, "changed materially")
        assertEquals("", read.format())
    }

    @Test
    fun `reads back what it writes, oldest first`() {
        val read = ReadSet()
        read.add("odmain-b", now + minute)
        read.add("odmain-a", now)
        assertEquals("odmain-a|29000000\nodmain-b|29000001", read.format())
        val back = ReadSet.parse(read.format())
        assertEquals(0, back.skipped)
        assertEquals(read.format(), back.value.format())
        val none = ReadSet.parse(null)
        assertEquals(0, none.value.size)
        assertEquals(0, none.skipped)
    }

    @Test
    fun `garbage lines are skipped and counted`() {
        val text =
            listOf(
                "ok|29000000",
                "no-bar",
                "|29000000",
                "bad uid!|29000000",
                "ok2|-1",
                "ok3|12345678901",
                "ok4|29000000|x",
                "ok5| 29000000",
                " ok6|29000000",
                "ok7|",
                "${"a".repeat(65)}|1",
                "",
                "ok8|1\r",
            ).joinToString("\n")
        val parsed = ReadSet.parse(text)
        assertEquals(1, parsed.value.size)
        assertEquals(11, parsed.skipped)
    }

    @Test
    fun `holds at most its cap, the newest kept`() {
        val text = (1..ReadSet.MAX + 5).joinToString("\n") { "u$it|$it" }
        val parsed = ReadSet.parse(text)
        assertEquals(ReadSet.MAX, parsed.value.size)
        assertEquals(5, parsed.skipped)
        assertTrue("u6" in parsed.value && "u5" !in parsed.value)
        val sent = SentSet()
        (1..SentSet.MAX + 1).forEach { sent.add("s$it", it * minute) }
        assertEquals(SentSet.MAX, sent.size)
        assertFalse("s1" in sent)
        assertTrue("s2" in sent)
    }

    @Test
    fun `thousands of short lines keep the newest, at most the cap`() {
        val chars = ('a'..'z') + ('A'..'Z') + ('0'..'9')
        val uids = chars.flatMap { a -> chars.map { b -> "$a$b" } }.take(3_000)
        // Ten minutes of 300 lines each, the newest minute last.
        val text = uids.mapIndexed { index, uid -> "$uid|${index / ReadSet.MAX}" }.joinToString("\n")
        assertTrue(text.length <= 16 * 1024, "${text.length}")
        val parsed = ReadSet.parse(text)
        assertEquals(ReadSet.MAX, parsed.value.size)
        assertEquals(3_000 - ReadSet.MAX, parsed.skipped)
        assertTrue(uids.last() in parsed.value)
        assertTrue(uids[2_700] in parsed.value)
        assertFalse(uids[2_699] in parsed.value, "an older minute dropped")
    }

    @Test
    fun `text over 16 KB is refused whole, and what it writes fits`() {
        val big = "u1|1\n" + "x".repeat(16 * 1024)
        val refused = ReadSet.parse(big)
        assertEquals(0, refused.value.size)
        assertEquals(1, refused.skipped)
        val read = ReadSet()
        (1..ReadSet.MAX).forEach { read.add("u" + "%063d".format(it), now + it * minute) }
        val text = read.format()
        assertTrue(text.length <= 16 * 1024, "${text.length}")
        val back = ReadSet.parse(text).value
        assertTrue(back.size < ReadSet.MAX)
        assertTrue("u" + "%063d".format(ReadSet.MAX) in back, "the newest kept")
    }

    @Test
    fun `a sent set knows my uids and refuses bad ones`() {
        val sent = SentSet()
        sent.add("odmain-1", now)
        sent.add("bad uid", now)
        sent.add("odmain-2", -minute)
        assertTrue("odmain-1" in sent)
        assertFalse("bad uid" in sent || "odmain-2" in sent)
        assertEquals("odmain-1|29000000", sent.format())
        val parsed = SentSet.parse(sent.format() + "\n|")
        assertEquals(1, parsed.value.size)
        assertEquals(1, parsed.skipped)
    }

    @Test
    fun `a made set reads back what it writes, holds few uids and lets one go`() {
        val made = MadeSet()
        made.add("odmain-1", now)
        made.add("bad uid", now)
        assertEquals("odmain-1|29000000", made.format())
        val parsed = MadeSet.parse(made.format() + "\n|")
        assertEquals(1, parsed.value.size)
        assertEquals(1, parsed.skipped)
        assertTrue(parsed.value.remove("odmain-1"))
        assertFalse(parsed.value.remove("odmain-1"), "once")
        assertFalse("odmain-1" in parsed.value)
        val many = MadeSet()
        (1..MadeSet.MAX + 1).forEach { many.add("m$it", it * minute) }
        assertEquals(MadeSet.MAX, many.size)
        assertFalse("m1" in many, "the oldest went")
    }

    @Test
    fun `an unread set reads back what it writes for its own server`() {
        val unread = UnreadSet("10.0.0.1:8089:ssl")
        unread.add("odmain-b", now + 30_000)
        unread.add("odmain-a", now - 5 * minute + 1)
        assertEquals("10.0.0.1:8089:ssl\nodmain-a|28999995\nodmain-b|29000000", unread.format())
        val parsed = UnreadSet.parse(unread.format(), "10.0.0.1:8089:ssl", now)
        assertEquals(0, parsed.skipped)
        assertEquals(setOf("odmain-a", "odmain-b"), parsed.value.uids)
        assertEquals(28_999_995 * minute, parsed.value["odmain-a"], "to the minute")
        assertEquals(29_000_000 * minute, parsed.value["odmain-b"])
        assertNull(parsed.value["odmain-c"])
        parsed.value.remove("odmain-a")
        assertEquals(setOf("odmain-b"), parsed.value.uids)
        assertEquals("10.0.0.1:8089:ssl\nodmain-b|29000000", parsed.value.format())
    }

    @Test
    fun `an unread set of another server, or with no server, reads as none`() {
        val text = "10.0.0.1:8089:ssl\nodmain-a|29000000"
        val other = UnreadSet.parse(text, "10.0.0.2:8089:ssl", now)
        assertEquals(emptySet(), other.value.uids)
        assertEquals("10.0.0.2:8089:ssl", other.value.server)
        assertEquals(0, other.skipped)
        for (server in listOf(null, "")) {
            val none = UnreadSet.parse(text, server, now)
            assertEquals(emptySet(), none.value.uids)
            assertEquals("", none.value.server)
            assertEquals(0, none.skipped)
        }
        assertEquals(emptySet(), UnreadSet.parse(null, "10.0.0.1:8089:ssl", now).value.uids)
        assertEquals(emptySet(), UnreadSet.parse("10.0.0.1:8089:ssl", "10.0.0.1:8089:ssl", now).value.uids, "no newline")
        assertEquals(emptySet(), UnreadSet.parse("odmain-a|29000000\n10.0.0.1:8089:ssl", "10.0.0.1:8089:ssl", now).value.uids)
        assertEquals(setOf("odmain-a"), UnreadSet.parse(text, "10.0.0.1:8089:ssl", now).value.uids)
    }

    @Test
    fun `an unread set drops entries over 7 days old and skips bad lines`() {
        val limit = (now - SeenLog.KEEP_MS) / minute
        val text = listOf("old|${limit - 1}", "edge|$limit", "new|29000000", "no-bar", "bad uid!|29000000", "late|-1").joinToString("\n")
        val parsed = UnreadSet.parse("s\n$text", "s", now)
        assertEquals(setOf("edge", "new"), parsed.value.uids)
        assertEquals(3, parsed.skipped, "the old one is dropped, not skipped")
    }

    @Test
    fun `an unread set holds at most the row cap, the newest kept`() {
        val unread = UnreadSet("s")
        (1..UnreadSet.MAX + 3).forEach { unread.add("u$it", now - 60 * minute + it * minute) }
        assertEquals(UnreadSet.MAX, unread.uids.size)
        assertTrue("u4" in unread.uids && "u3" !in unread.uids)
        val text = "s\n" + (1..UnreadSet.MAX + 3).joinToString("\n") { "u$it|${29_000_000 - 100 + it}" }
        val parsed = UnreadSet.parse(text, "s", now)
        assertEquals(UnreadSet.MAX, parsed.value.uids.size)
        assertEquals(3, parsed.skipped)
        assertTrue("u4" in parsed.value.uids && "u3" !in parsed.value.uids)
        val huge = UnreadSet.parse("s\nu1|1\n" + "x".repeat(16 * 1024), "s", now)
        assertEquals(emptySet(), huge.value.uids, "over 16 Ki characters is refused whole")
        assertEquals(1, huge.skipped)
    }
}
