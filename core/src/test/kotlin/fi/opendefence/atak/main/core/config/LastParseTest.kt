package fi.opendefence.atak.main.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class LastParseTest {
    private val parsed = mutableListOf<String?>()
    private val reported = mutableListOf<List<String>>()
    private val last = LastParse { text: String? -> parsed.add(text).let { listOf(text.orEmpty()) } }

    private fun read(text: String?) = last.of(text) { reported.add(it) }

    @Test
    fun `the same text is parsed and reported once`() {
        val first = read("a")
        assertSame(first, read("a"))
        assertSame(first, read(String(charArrayOf('a'))), "an equal text, not only the same string")
        assertEquals(listOf<String?>("a"), parsed)
        assertEquals(listOf(listOf("a")), reported)
    }

    @Test
    fun `a changed text is parsed again, but each text is reported once`() {
        listOf(null, null, "b", "a", "b", "a", "", null).forEach(::read)
        assertEquals(listOf(null, "b", "a", "b", "a", "", null), parsed)
        assertEquals(listOf(listOf(""), listOf("b"), listOf("a"), listOf("")), reported, "no text and an empty one are two")
    }

    @Test
    fun `past the cap, texts are reported again rather than hidden`() {
        (0..LastParse.MAX_REPORTED).forEach { read("t$it") }
        read("t0")
        assertEquals(LastParse.MAX_REPORTED + 2, reported.size)
    }
}
