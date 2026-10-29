package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.Effect
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Priority
import fi.opendefence.atak.main.core.item.isUid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The fixed parts of Request fires, `contract/README.md`. */
class FireRequestTest {
    @Test
    fun `the feed and the lapse are the contract's`() {
        assertEquals("FIRES", FireRequest.FEED)
        assertEquals(7_200L, FireRequest.LAPSE_S)
    }

    @Test
    fun `the uid is odmain-req- and the id, a CoT uid`() {
        // pragma: allowlist nextline secret
        val id = "0123456789abcdef0123456789abcdef"
        assertEquals("odmain-req-$id", FireRequest.uid(id))
        assertTrue(isUid(FireRequest.uid(id)))
    }

    @Test
    fun `the title is Fires and the name, without the placing stamp`() {
        assertEquals("Fires: PANSSARI", FireRequest.title("PANSSARI"))
        assertEquals("Fires: PANSSARI", FireRequest.title("161605OCT26-PANSSARI"))
    }

    @Test
    fun `a long name is cut so the whole fits a label`() {
        val title = FireRequest.title("A".repeat(60))
        assertEquals("Fires: " + "A".repeat(16) + "…", title)
        assertEquals(ConfigText.MAX_LABEL, title.length)
        listOf("A".repeat(17), "A".repeat(18), "B".repeat(24), "😀".repeat(30)).forEach {
            assertTrue(ConfigText.isLabel(FireRequest.title(it)), it)
        }
    }

    @Test
    fun `a name that may not be shown reads as a diamond`() {
        listOf("", "bad‮name", "tab\tname").forEach { assertEquals("Fires: ◆", FireRequest.title(it), it) }
    }

    @Test
    fun `the request is a fires request asked now, in whole seconds`() {
        val request = FireRequest.request("abc", "odmain-enemy-3", Priority.HIGH, Effect.IND, 1_792_490_400_999L)
        assertEquals(
            mapOf(
                "v" to "1",
                "k" to "req",
                "id" to "abc",
                "r" to "fires",
                "t" to "odmain-enemy-3",
                "p" to "high",
                "e" to "ind",
                "ts" to "1792490400",
            ),
            OdmainDetail.encode(request),
        )
    }

    @Test
    fun `the remarks say the priority and the effect in words`() {
        assertEquals("Priority: high\nEffect: drone", FireRequest.remarks(Priority.HIGH, Effect.UAS))
        assertEquals("Priority: normal\nEffect: any", FireRequest.remarks(Priority.NORMAL, Effect.ANY))
        assertEquals("Priority: low\nEffect: indirect", FireRequest.remarks(Priority.LOW, Effect.IND))
    }
}
