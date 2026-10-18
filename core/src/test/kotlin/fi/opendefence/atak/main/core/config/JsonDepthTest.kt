package fi.opendefence.atak.main.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JsonDepthTest {
    private fun within(text: String) = JsonDepth.within(text.toByteArray(Charsets.UTF_8))

    @Test
    fun `TAK's answers pass, with their strings, numbers and literals`() {
        val change =
            """{"version":"3","type":"MissionChange","data":[{"isFederatedChange":false,"type":"ADD_CONTENT",""" +
                """"details":{"type":"a-h-G","callsign":"Pää [1]","location":{"lat":60.17,"lon":-2.4E1}},"x":null}],""" +
                "\n \"nodeId\" : \"32b5\"\t}\r\n"
        assertTrue(within(change))
        assertEquals(change, JsonDepth.text(change.toByteArray(Charsets.UTF_8)))
        assertTrue(within("""{"data":[]}"""))
    }

    @Test
    fun `nesting past the cap is refused, and brackets in strings do not count`() {
        assertTrue(within("[".repeat(16) + "]".repeat(16)))
        assertFalse(within("[".repeat(17) + "]".repeat(17)))
        assertFalse(within("[".repeat(1 shl 20)), "a megabyte of brackets stops at the cap")
        assertTrue(within("""{"a":"${"[".repeat(40)}"}"""))
        assertTrue(within("""{"a":"\"${"[".repeat(40)}"}"""), "an escaped quote stays in its string")
        assertFalse(within("""{"a":"\\"${"[".repeat(17)}"""), "an escaped backslash ends no string")
        assertFalse(within("]["), "a close before its open")
    }

    @Test
    fun `org_json's lenient forms are refused, so none hides a bracket`() {
        listOf(
            """{'a':"x"}""",
            """{"a":1/* " */}""",
            """{"a":1}// """",
            """{"a":1}# """",
            """{"a"=1}""",
            """{"a":1;"b":2}""",
            """{abc:1}""",
            """["a",true"${"[".repeat(20)}"]""",
            """["a""b"]""",
            "\"a\"",
            "﻿{}",
            "{\"a\":1}\u000C",
        ).forEach { assertFalse(within(it), it) }
    }

    @Test
    fun `text is read only from UTF-8 within the cap`() {
        assertNull(JsonDepth.text(null))
        assertNull(JsonDepth.text(byteArrayOf('['.code.toByte(), 0xC3.toByte(), ']'.code.toByte())), "a byte past 0x7F outside a string")
        assertNull(JsonDepth.text(byteArrayOf('"'.code.toByte(), 0xC3.toByte(), '"'.code.toByte())), "not UTF-8")
        assertNull(JsonDepth.text("[".repeat(17).toByteArray()))
    }
}
