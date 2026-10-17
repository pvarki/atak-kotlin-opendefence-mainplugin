package fi.opendefence.atak.main.core.config

import java.security.MessageDigest

/**
 * The parse of the text read last under one config key. The same text again gives the same result without parsing it,
 * and what a parse skipped is reported once for each distinct text, even when the key changes back to one. Each
 * reported text is kept as its SHA-256, so a crafted text cannot pass for one reported before.
 */
class LastParse<T>(
    private val parse: (String?) -> T,
) {
    private var last: Pair<String?, T>? = null
    private val reported = HashSet<String>()

    /** [text] parsed, or its parse from last time; [fresh] gets the parse of a text it has not had before. */
    fun of(
        text: String?,
        fresh: (T) -> Unit,
    ): T {
        last?.let { (was, parsed) -> if (was == text) return parsed }
        return parse(text).also {
            last = text to it
            if (reported.size >= MAX_REPORTED) reported.clear() // reported again rather than hidden
            if (reported.add(digest(text))) fresh(it)
        }
    }

    internal companion object {
        const val MAX_REPORTED = 256
    }
}

// The SHA-256 of [text], one character per byte; no text is the empty string, which no digest gives.
private fun digest(text: String?): String =
    text?.let { String(MessageDigest.getInstance("SHA-256").digest(it.toByteArray(Charsets.UTF_8)), Charsets.ISO_8859_1) }.orEmpty()
