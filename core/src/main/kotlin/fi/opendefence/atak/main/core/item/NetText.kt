package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.send.Feed
import java.text.Normalizer
import java.util.Locale

/**
 * Text from the network as the Inbox, its card, its banners and its timelines show it: a mark's title, a contact's
 * callsign, a feed's name. It refuses and never changes: refused text is not shown at all, and the caller falls back
 * to the type's name, or to nothing. The checks read the phone's own Unicode tables, so a character newer than them
 * counts as unassigned and is refused.
 */
object NetText {
    /** The most combining marks in a row: two carry Vietnamese, more stack over the rows above. */
    const val MAX_MARKS = 2

    /**
     * Whether [text] may be shown: [ConfigText.isText] (1 to [max] characters, no `|`, control, format or surrogate
     * characters); no line or paragraph separator; no private-use, unassigned or noncharacter code point; no hidden
     * character that draws nothing (fillers, variation selectors, the blank Braille pattern, the object replacement);
     * at most [MAX_MARKS] combining marks in a row, and none first; and not blank: at least one character that is
     * neither a space nor a mark.
     */
    fun isText(
        text: String,
        max: Int,
    ): Boolean {
        if (!ConfigText.isText(text, max) || isMark(Character.getType(text[0]))) return false
        var marks = 0
        var drawn = false
        for (c in text) {
            val type = Character.getType(c)
            if (isRefused(type) || isNoncharacter(c) || isHidden(c)) return false
            marks = if (isMark(type)) marks + 1 else 0
            if (marks > MAX_MARKS) return false
            drawn = drawn || (marks == 0 && !c.isWhitespace())
        }
        return drawn
    }

    /** [text] when it may be shown, else null. */
    fun shown(
        text: String?,
        max: Int,
    ): String? = text?.takeIf { isText(it, max) }

    /**
     * Whether the feed name [name] may be shown, in the Inbox and in Send to…: [isText], which holds [Feed.isName]; no
     * letters from two of the Latin, Cyrillic and Greek scripts; none of ODMain's own source words, Direct and Local in
     * English or Finnish, as [reserved] reads them, so a feed item never reads as one that came straight here; and no
     * lookalike of a [known] feed, a name that [fold]s like one but is not exactly it.
     */
    fun isFeedName(
        name: String,
        known: Set<String>,
    ): Boolean {
        if (!isText(name, Feed.MAX_NAME) || mixesScripts(name)) return false
        val folded = fold(name)
        if (reserved(name) in SOURCE_WORDS) return false
        if (name in known) return true
        return known.none { fold(it) == folded }
    }

    /**
     * The feeds a lookalike is measured against: the admin's [admin] feeds and Data Sync's [writable] ones, less a
     * writable lookalike of an admin feed (Send to… hides it too) and any name [isFeedName] refuses.
     */
    fun knownFeeds(
        admin: Collection<String>,
        writable: Collection<String>,
    ): Set<String> {
        val adminNames = admin.toSet()
        return (admin + writable).filterTo(LinkedHashSet()) { isFeedName(it, adminNames) }
    }

    /**
     * A name as lookalikes compare, never shown: spaces and hidden characters dropped, each Cyrillic, Greek, fullwidth
     * or letterlike letter drawn like a Latin one taken as that letter, then case-folded. Two names that fold alike are
     * lookalikes. Send to… uses the same fold.
     */
    fun fold(name: String): String {
        val key = StringBuilder(name.length)
        for (c in name) {
            if (!c.isWhitespace() && !isHidden(c)) key.append(latin(c))
        }
        return key.toString().lowercase(Locale.ROOT)
    }

    /**
     * A name as ODMain's reserved-name checks compare it, whole, never shown: stricter than [fold], which it starts
     * from. Then compatibility-decomposed (NFKD); a dotted or dotless i, an l and a 1 taken as i, and a 0 as o; and
     * every character but an ASCII letter or digit dropped, combining marks and letters drawn as punctuation with them,
     * as every reserved name is ASCII. `Direct.`, `D i r e c t`, `Dírect`, `DİRECT` and `DlRECT` all read `direct`;
     * `Directorate` does not.
     */
    fun reserved(name: String): String {
        val key = StringBuilder(name.length)
        for (c in Normalizer.normalize(fold(name), Normalizer.Form.NFKD)) {
            when (val letter = latin(c).lowercaseChar()) {
                DOTLESS_I, 'l', '1' -> key.append('i')
                '0' -> key.append('o')
                in 'a'..'z', in '0'..'9' -> key.append(letter)
            }
        }
        return key.toString()
    }

    /**
     * Whether [text] has letters from two or more of the Latin, Cyrillic and Greek scripts, as in a Cyrillic O and B
     * beside a Latin S. Told by the ranges of their Unicode blocks: `Character.UnicodeScript` needs API 24, minSdk is 21.
     */
    fun mixesScripts(text: String): Boolean {
        var seen: Script? = null
        for (c in text) {
            if (!isLetter(Character.getType(c))) continue
            val script = script(c) ?: continue
            if (seen != null && script != seen) return true
            seen = script
        }
        return false
    }

    // Line and paragraph separators, private use, and unassigned by the phone's tables.
    private fun isRefused(type: Int): Boolean =
        when (type) {
            Character.LINE_SEPARATOR.toInt(),
            Character.PARAGRAPH_SEPARATOR.toInt(),
            Character.PRIVATE_USE.toInt(),
            Character.UNASSIGNED.toInt(),
            -> true

            else -> false
        }

    // The noncharacters of the Basic Multilingual Plane, never left to the tables; the others are outside it.
    private fun isNoncharacter(c: Char): Boolean = c in '\uFDD0'..'\uFDEF' || c == '\uFFFE' || c == '\uFFFF'

    // What draws nothing and is not a format character, which ConfigText refuses: the combining grapheme joiner, the
    // Hangul fillers, the Khmer inherent vowels, the Mongolian and the other variation selectors, the blank Braille
    // pattern and the object replacement.
    private fun isHidden(c: Char): Boolean =
        c == '\u034F' ||
            c in '\u115F'..'\u1160' ||
            c in '\u17B4'..'\u17B5' ||
            c in '\u180B'..'\u180F' ||
            c == '\u2800' ||
            c == '\u3164' ||
            c in '\uFE00'..'\uFE0F' ||
            c == '\uFFA0' ||
            c == '\uFFFC'

    private fun isMark(type: Int): Boolean =
        when (type) {
            Character.NON_SPACING_MARK.toInt(),
            Character.ENCLOSING_MARK.toInt(),
            Character.COMBINING_SPACING_MARK.toInt(),
            -> true

            else -> false
        }

    private fun isLetter(type: Int): Boolean =
        when (type) {
            Character.UPPERCASE_LETTER.toInt(),
            Character.LOWERCASE_LETTER.toInt(),
            Character.TITLECASE_LETTER.toInt(),
            Character.MODIFIER_LETTER.toInt(),
            Character.OTHER_LETTER.toInt(),
            -> true

            else -> false
        }

    // The Latin letter [c] is drawn like, else [c]: fullwidth ASCII by its offset, the Kelvin and Angstrom signs, and
    // the Cyrillic and Greek letters of LIKE_LATIN.
    private fun latin(c: Char): Char =
        when (c) {
            in '\uFF01'..'\uFF5E' -> c - FULLWIDTH
            '\u212A' -> 'K'
            '\u212B' -> '\u00C5'
            else -> LIKE_LATIN[c] ?: c
        }

    // Latin: Basic Latin to IPA Extensions, the phonetic extensions, Extended Additional, C, D and E, fullwidth letters,
    // and the Kelvin and Angstrom signs. Greek: Greek, Greek Extended and the Ohm sign. Cyrillic: Cyrillic, its
    // supplement and Extended A, B and C. Only letters are asked.
    private fun script(c: Char): Script? =
        when (c) {
            in '\u0000'..'\u02AF', in '\u1D00'..'\u1DBF', in '\u1E00'..'\u1EFF', in '\u2C60'..'\u2C7F', in '\uA720'..'\uA7FF',
            in '\uAB30'..'\uAB6F', in '\uFF21'..'\uFF3A', in '\uFF41'..'\uFF5A', '\u212A', '\u212B',
            -> Script.LATIN

            in '\u0370'..'\u03FF', in '\u1F00'..'\u1FFF', '\u2126' -> Script.GREEK

            in '\u0400'..'\u052F', in '\u1C80'..'\u1C8F', in '\u2DE0'..'\u2DFF', in '\uA640'..'\uA69F' -> Script.CYRILLIC

            else -> null
        }

    private enum class Script { LATIN, CYRILLIC, GREEK }

    private const val FULLWIDTH = 0xFEE0
    private const val DOTLESS_I = '\u0131'

    // Cyrillic and Greek letters drawn like a Latin one, each beside the Latin letter it reads as, by code point.
    private val LIKE_LATIN: Map<Char, Char> =
        mapOf(
            // Cyrillic capitals.
            '\u0410' to 'A',
            '\u0412' to 'B',
            '\u0415' to 'E',
            '\u0405' to 'S',
            '\u0406' to 'I',
            '\u0408' to 'J',
            '\u041A' to 'K',
            '\u041C' to 'M',
            '\u041D' to 'H',
            '\u041E' to 'O',
            '\u0420' to 'P',
            '\u0421' to 'C',
            '\u0422' to 'T',
            '\u0425' to 'X',
            '\u0423' to 'Y',
            '\u04AE' to 'Y',
            '\u051A' to 'Q',
            '\u051C' to 'W',
            '\u04C0' to 'I',
            '\u0474' to 'V',
            '\u04BA' to 'H',
            // Cyrillic small letters.
            '\u0430' to 'a',
            '\u0435' to 'e',
            '\u043E' to 'o',
            '\u0440' to 'p',
            '\u0441' to 'c',
            '\u0443' to 'y',
            '\u0445' to 'x',
            '\u0455' to 's',
            '\u0456' to 'i',
            '\u0458' to 'j',
            '\u04BB' to 'h',
            '\u051B' to 'q',
            '\u051D' to 'w',
            '\u04CF' to 'l',
            '\u04AF' to 'y',
            '\u0501' to 'd',
            '\u0475' to 'v',
            // Greek capitals.
            '\u0391' to 'A',
            '\u0392' to 'B',
            '\u0395' to 'E',
            '\u0396' to 'Z',
            '\u0397' to 'H',
            '\u0399' to 'I',
            '\u039A' to 'K',
            '\u039C' to 'M',
            '\u039D' to 'N',
            '\u039F' to 'O',
            '\u03A1' to 'P',
            '\u03A4' to 'T',
            '\u03A5' to 'Y',
            '\u03A7' to 'X',
            '\u03F9' to 'C',
            '\u037F' to 'J',
            // Greek small letters.
            '\u03B1' to 'a',
            '\u03B9' to 'i',
            '\u03BA' to 'k',
            '\u03BD' to 'v',
            '\u03BF' to 'o',
            '\u03C1' to 'p',
            '\u03C5' to 'u',
            '\u03C7' to 'x',
            '\u03F2' to 'c',
            '\u03F3' to 'j',
        )

    // ODMain's own source words, as [reserved] reads them: after LIKE_LATIN, which it reads.
    private val SOURCE_WORDS = setOf("Direct", "Suoraan", "Local", "Paikallinen").mapTo(HashSet(), ::reserved)
}
