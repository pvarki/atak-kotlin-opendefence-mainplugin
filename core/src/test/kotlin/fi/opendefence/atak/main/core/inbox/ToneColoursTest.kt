package fi.opendefence.atak.main.core.inbox

import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ToneColoursTest {
    // `:app`'s Look.SURFACE, TEXT and MUTED, which it passes in or draws with: the fill of a row with no tone, and its text.
    private val surface = 0xFF2C2C2E.toInt()
    private val text = 0xFFFFFFFF.toInt()
    private val plainMuted = 0xFF8E8E93.toInt()

    private val tones = Tone.entries.filter { it != Tone.NONE }
    private val tints = tones.associateWith { checkNotNull(ToneColours.tint(it, surface)) { "$it" } }

    // WCAG 2.x relative luminance and contrast ratio.
    private fun luminance(colour: Int): Double {
        fun channel(shift: Int): Double {
            val c = ((colour ushr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    private fun contrast(
        a: Int,
        b: Int,
    ): Double {
        val high = maxOf(luminance(a), luminance(b))
        val low = minOf(luminance(a), luminance(b))
        return (high + 0.05) / (low + 0.05)
    }

    @Test
    fun `each tone has its stripe colour, and none has no stripe and no tint`() {
        assertNull(ToneColours.stripe(Tone.NONE))
        assertNull(ToneColours.tint(Tone.NONE, surface))
        assertEquals(0xFFFF453A.toInt(), ToneColours.stripe(Tone.URGENT))
        assertEquals(0xFFFFCC00.toInt(), ToneColours.stripe(Tone.MISSING))
        assertEquals(0xFF0A84FF.toInt(), ToneColours.stripe(Tone.CHANGE))
        assertEquals(0xFF30D158.toInt(), ToneColours.stripe(Tone.DONE))
        assertEquals(4, tones.map { ToneColours.stripe(it) }.toSet().size)
        assertEquals(4, tints.values.toSet().size)
    }

    @Test
    fun `a tint is its stripe colour over the surface, 14 percent for red and 12 for the rest, one opaque colour`() {
        assertEquals(0xFF4A3030.toInt(), tints.getValue(Tone.URGENT))
        assertEquals(0xFF453F28.toInt(), tints.getValue(Tone.MISSING))
        assertEquals(0xFF283747.toInt(), tints.getValue(Tone.CHANGE))
        assertEquals(0xFF2C4033.toInt(), tints.getValue(Tone.DONE))
        tints.forEach { (tone, tint) ->
            assertEquals(0xFF, tint ushr 24, "$tone opaque")
            assertNotEquals(surface, tint, "$tone")
        }
    }

    @Test
    fun `a tint is blended over the surface it is given, so the app's fill and the tint cannot drift`() {
        val black = 0xFF000000.toInt()
        assertEquals(0xFF240A08.toInt(), ToneColours.tint(Tone.URGENT, black))
        assertEquals(0xFF06190B.toInt(), ToneColours.tint(Tone.DONE, black))
        for (tone in tones) assertNotEquals(tints.getValue(tone), ToneColours.tint(tone, black), "$tone")
    }

    @Test
    fun `none of the top is the base and all of it is the top, both opaque`() {
        assertEquals(surface, ToneColours.blend(surface, ToneColours.RED, 0))
        assertEquals(ToneColours.RED, ToneColours.blend(surface, ToneColours.RED, 100))
        assertEquals(0xFF000000.toInt(), ToneColours.blend(0x00000000, 0x00FFFFFF, 0))
        assertEquals(0xFFFFFFFF.toInt(), ToneColours.blend(0x00000000, 0x00FFFFFF, 100))
    }

    @Test
    fun `a share is worked per channel and rounded to the nearest step`() {
        assertEquals(0xFF808080.toInt(), ToneColours.blend(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 50)) // 127.5 up
        assertEquals(0xFF102040.toInt(), ToneColours.blend(0xFF000000.toInt(), 0xFF4080FF.toInt(), 25)) // 16, 32, 63.75 up
        assertEquals(0xFF000003.toInt(), ToneColours.blend(0xFF000000.toInt(), 0xFF0000FF.toInt(), 1)) // 2.55 up
        assertEquals(0xFF000000.toInt(), ToneColours.blend(0xFF000000.toInt(), 0xFF00001F.toInt(), 1)) // 0.31 down
    }

    @Test
    fun `a share outside 0 to 100 is cut to it`() {
        val base = surface
        val top = ToneColours.GREEN
        assertEquals(base, ToneColours.blend(base, top, -5))
        assertEquals(top, ToneColours.blend(base, top, 140))
    }

    @Test
    fun `the muted text of a row in a tone keeps 4_5 to 1 on every tint, and so does the main text`() {
        for ((tone, tint) in tints) {
            assertTrue(contrast(ToneColours.MUTED_ON_TINT, tint) >= 4.5, "$tone muted ${contrast(ToneColours.MUTED_ON_TINT, tint)}")
            assertTrue(contrast(text, tint) >= 4.5, "$tone text ${contrast(text, tint)}")
        }
    }

    @Test
    fun `the muted text of a row with no tone is too dim on the tints, which is why a tone has its own`() {
        assertTrue(tints.values.any { contrast(plainMuted, it) < 4.5 })
    }
}
