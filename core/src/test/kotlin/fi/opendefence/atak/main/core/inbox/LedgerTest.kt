package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
}
