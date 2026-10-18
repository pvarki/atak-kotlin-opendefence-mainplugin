package fi.opendefence.atak.main.core.sheet

import kotlin.test.Test
import kotlin.test.assertEquals

class WordFitTest {
    @Test
    fun `a word that fits keeps the size`() {
        assertEquals(36f, wordFitSize(36f, 30f, widest = 100f, room = 120f))
        assertEquals(36f, wordFitSize(36f, 30f, widest = 120f, room = 120f))
    }

    @Test
    fun `a wider word gets the text smaller in proportion`() {
        assertEquals(33f, wordFitSize(36f, 30f, widest = 132f, room = 121f))
    }

    @Test
    fun `never below the smallest size`() {
        assertEquals(30f, wordFitSize(36f, 30f, widest = 400f, room = 121f))
    }

    @Test
    fun `no room yet keeps the size`() {
        assertEquals(36f, wordFitSize(36f, 30f, widest = 132f, room = 0f))
    }
}
