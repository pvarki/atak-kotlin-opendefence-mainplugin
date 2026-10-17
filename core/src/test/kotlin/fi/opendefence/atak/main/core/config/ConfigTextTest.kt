package fi.opendefence.atak.main.core.config

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConfigTextTest {
    @Test
    fun `a label may be in any script`() {
        listOf("1K", "LÄÄKR", "Ålänningar", "Взвод 2", "فصيل", "מחלקה", "Jääkäri-ryhmä").forEach {
            assertTrue(ConfigText.isLabel(it), it)
        }
    }

    @Test
    fun `a label has nothing ATAK draws as a box or that tricks the reader`() {
        listOf(
            "" to "empty",
            "x".repeat(25) to "too long",
            "a|b" to "a separator",
            "a\nb" to "a control character",
            "bad\u202Ename" to "a bidi override",
            "TJR \uD83D\uDE80" to "an emoji",
            "\uD835\uDC00" to "a letter outside the plane",
            "half \uD83D" to "half a character",
        ).forEach { (text, why) -> assertFalse(ConfigText.isLabel(text), why) }
    }
}
