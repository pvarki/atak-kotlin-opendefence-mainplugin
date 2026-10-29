package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.Effect
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Priority
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.symbol.Identity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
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
    fun `an area's request carries g`() {
        val request = FireRequest.request("abc", "u-area-1", Priority.NORMAL, Effect.ANY, 1_792_490_400_999L, area = true)
        assertEquals("area", OdmainDetail.encode(request)["g"])
        assertNull(OdmainDetail.encode(FireRequest.request("abc", "u-1", Priority.NORMAL, Effect.ANY, 1_792_490_400_999L))["g"])
    }

    private fun target(
        type: String,
        how: String? = "h-e",
        point: Boolean = true,
        closed: Boolean = false,
        identity: Identity? = null,
        own: Boolean = false,
    ) = FireRequest.target(type, how, point, closed, identity, own)

    @Test
    fun `a hostile or unknown point mark is a mark, anyone's but this device's marker, a contact or a machine's track`() {
        listOf("a-h-G-U-C-I", "a-h-A", "a-u-G", "a-u-G-E-V", "a-h-", "a-u-").forEach {
            assertEquals(FireTarget.MARK, target(it), it)
            assertEquals(FireTarget.MARK, target(it, how = null), "no how: $it")
            assertEquals(FireTarget.MARK, target(it, how = "h-g-i-g-o"), "hand-placed: $it")
        }
        listOf("a-f-G", "a-n-G", "a-s-G", "a-j-G", "a-p-G", "a-h", "a-hx-G", "b-m-p-s-m", "b-m-p-w", "u-d-f", "b-m-r", "u-rb-a", "")
            .forEach { assertNull(target(it), "not a hostile or unknown mark: $it") }
        assertNull(target("a-h-G", own = true), "this device's own marker or a TAK contact")
        assertNull(target("a-u-G", own = true))
        assertNull(target("a-h-G", how = "m-g"), "a machine's track")
        assertNull(target("a-u-G", how = "m-"))
        assertEquals(FireTarget.MARK, target("a-h-G", how = "x-m-g"), "m- only at the start of how")
        assertEquals(FireTarget.MARK, target("a-h-G", identity = Identity.FRIEND), "a mark's identity is its type's")
    }

    @Test
    fun `a closed drawing with no identity or a hostile or unknown one is an area`() {
        listOf("u-d-r", "u-d-c-c", "u-d-c-e").forEach {
            listOf(null, Identity.HOSTILE, Identity.UNKNOWN).forEach { identity ->
                assertEquals(FireTarget.AREA, target(it, point = false, identity = identity), "$it $identity")
                assertEquals(FireTarget.AREA, target(it, point = false, closed = true, identity = identity, how = null), "$it closed")
            }
        }
        listOf(null, Identity.HOSTILE, Identity.UNKNOWN).forEach {
            assertEquals(FireTarget.AREA, target("u-d-f", point = false, closed = true, identity = it), "a closed freeform shape $it")
        }
    }

    @Test
    fun `an open line, a friendly or neutral area and any other item is no target`() {
        assertNull(target("u-d-f", point = false, closed = false), "an open u-d-f line")
        assertNull(target("u-d-f", point = false, closed = false, identity = Identity.HOSTILE), "an open line, even a hostile one")
        listOf("u-d-r", "u-d-c-c", "u-d-c-e", "u-d-f").forEach {
            assertNull(target(it, point = false, closed = true, identity = Identity.FRIEND), "a friendly area: $it")
            assertNull(target(it, point = false, closed = true, identity = Identity.NEUTRAL), "a neutral area: $it")
        }
        listOf("u-d-f-m", "u-d-p", "u-d-c", "u-d-r-x", "u-d-", "u-rb-a", "b-m-r", "b-m-p-s-m", "b-a-o-tbl", "u-r-b-bullseye", "").forEach {
            assertNull(target(it, point = false, closed = true), "not an area: $it")
        }
        assertNull(target("u-d-r", point = true), "a marker is no area")
        assertNull(target("u-d-f", point = true, closed = true))
    }

    @Test
    fun `the remarks say the priority and the effect in words`() {
        assertEquals("Priority: high\nEffect: drone", FireRequest.remarks(Priority.HIGH, Effect.UAS))
        assertEquals("Priority: normal\nEffect: any", FireRequest.remarks(Priority.NORMAL, Effect.ANY))
        assertEquals("Priority: low\nEffect: indirect", FireRequest.remarks(Priority.LOW, Effect.IND))
    }
}
