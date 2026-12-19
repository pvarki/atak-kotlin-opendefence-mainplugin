package fi.opendefence.atak.main.core.inbox

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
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

    // What an Inbox of this start makes of [extras] as a post: parsed, then the nonce checked before any quota.
    private fun receive(
        inbox: Inbox,
        extras: Map<String, String>,
    ): Change = InboxPost.parse(extras, TEST_SOURCES)?.let { inbox.post(it, TEST_NONCE, 0) } ?: Change.IGNORED

    @Test
    fun `accepts every accept fixture`() {
        val accepted = fixtures("accept.txt")
        assertTrue(accepted.size >= 13)
        accepted.forEach { (name, extras) -> assertEquals(Change.RAISED, receive(Inbox(), extras), name) }
    }

    @Test
    fun `drops every reject fixture`() {
        val rejected = fixtures("reject.txt")
        assertTrue(rejected.size >= 35)
        rejected.forEach { (name, extras) -> assertEquals(Change.IGNORED, receive(Inbox(), extras), name) }
    }

    @Test
    fun `a post without this start's nonce is forged, and only that`() {
        val rejected = fixtures("reject.txt")
        val forged = setOf("no nonce", "a nonce of another start")
        rejected.forEach { (name, extras) ->
            val inbox = Inbox()
            receive(inbox, extras)
            assertEquals(if (name in forged) 1 else 0, inbox.forged, name)
        }
        forged.forEach { assertNotNull(InboxPost.parse(rejected.getValue(it), TEST_SOURCES), "well formed: $it") }
    }

    @Test
    fun `reads the escapes`() {
        assertEquals("a‮b\\c", unescape("a\\u202Eb\\\\c"))
        assertEquals("Tank ‮knat", fixtures("reject.txt").getValue("a bidi override in the title")["title"])
    }
}
