package fi.opendefence.atak.main.core.inbox

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The executable side of the fixtures in `contract/inbox/`, which other languages read too. */
class InboxPostFixturesTest {
    // The fixtures of [file], by name, in the format its header gives.
    private fun fixtures(file: String): Map<String, Map<String, String>> {
        val text = File("../contract/inbox/$file").readText()
        val named =
            text.split(Regex("\n\\s*\n")).filter { it.startsWith("## ") }.associate { block ->
                val lines = block.trim().lines()
                lines.first().removePrefix("## ") to
                    lines.drop(1).associate { it.substringBefore('=') to unescape(it.substringAfter('=')) }
            }
        assertEquals(text.lines().count { it.startsWith("## ") }, named.size, "every fixture read, each name once")
        return named
    }

    private fun unescape(text: String): String =
        Regex("\\\\(u[0-9A-Fa-f]{4}|\\\\)").replace(text) { m ->
            val code = m.groupValues[1]
            if (code == "\\") {
                "\\"
            } else {
                code
                    .substring(1)
                    .toInt(16)
                    .toChar()
                    .toString()
            }
        }

    @Test
    fun `accepts every accept fixture`() {
        val accepted = fixtures("accept.txt")
        assertTrue(accepted.size >= 9)
        accepted.forEach { (name, extras) -> assertNotNull(InboxPost.parse(extras, TEST_SOURCES), name) }
    }

    @Test
    fun `drops every reject fixture`() {
        val rejected = fixtures("reject.txt")
        assertTrue(rejected.size >= 29)
        rejected.forEach { (name, extras) -> assertNull(InboxPost.parse(extras, TEST_SOURCES), name) }
    }

    @Test
    fun `reads the escapes`() {
        assertEquals("a‮b\\c", unescape("a\\u202Eb\\\\c"))
        assertEquals("Tank ‮knat", fixtures("reject.txt").getValue("a bidi override in the title")["title"])
    }
}
