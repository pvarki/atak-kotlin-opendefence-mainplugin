package fi.opendefence.atak.main.core.config

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** Reading untrusted bytes: never past a cap, whatever the source says it holds, and text only when it is UTF-8. */
object Capped {
    /** All of [input], or null when it holds more than [cap] bytes; never more than [cap] + 1 bytes are read. */
    fun read(
        input: InputStream,
        cap: Int,
    ): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(CHUNK)
        while (out.size() <= cap) {
            val read = input.read(buffer, 0, minOf(buffer.size, cap + 1 - out.size()))
            if (read < 0) return out.toByteArray()
            out.write(buffer, 0, read)
        }
        return null
    }

    /** [bytes] as text, or null unless they are well-formed UTF-8. */
    fun utf8(bytes: ByteArray): String? =
        try {
            Charsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }

    private const val CHUNK = 8192
}
