package fi.opendefence.atak.main.core.config

import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CappedTest {
    // Endless bytes that count what was read: a source that never ends must still stop at the cap.
    private class Endless : InputStream() {
        var read = 0

        override fun read(): Int = 7.also { read++ }
    }

    @Test
    fun `bytes up to the cap come back whole`() {
        val bytes = ByteArray(20_000) { it.toByte() }
        assertContentEquals(bytes, Capped.read(ByteArrayInputStream(bytes), 20_000))
        assertContentEquals(ByteArray(0), Capped.read(ByteArrayInputStream(ByteArray(0)), 0))
    }

    @Test
    fun `one byte over the cap is refused, and no more than that is read`() {
        assertNull(Capped.read(ByteArrayInputStream(ByteArray(20_001)), 20_000))
        assertNull(Capped.read(ByteArrayInputStream(ByteArray(1)), 0))
        val endless = Endless()
        assertNull(Capped.read(endless, 10_000))
        assertEquals(10_001, endless.read)
    }

    @Test
    fun `text is only well-formed UTF-8`() {
        assertEquals("Jääkäri", Capped.utf8("Jääkäri".toByteArray(Charsets.UTF_8)))
        assertEquals("", Capped.utf8(ByteArray(0)))
        assertNull(Capped.utf8(byteArrayOf(0x4a, 0xe4.toByte(), 0x4a)), "Latin-1")
        assertNull(Capped.utf8(byteArrayOf(0xed.toByte(), 0xa0.toByte(), 0x80.toByte())), "a lone surrogate")
    }
}
