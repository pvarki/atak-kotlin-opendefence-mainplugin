package fi.opendefence.atak.main.core.symbol

/**
 * The version digits of the 20-digit codes ODMain keeps and exchanges: APP-6D's `10`. Files, favourites, setups, hand-offs
 * and the Inbox carry this form, and older builds read only it.
 */
const val CANONICAL_VERSION = 10

/**
 * The version digits of the symbol table ATAK resolves codes through, and so of the codes ODMain hands ATAK: 2525D's `11`,
 * on every line. From 5.6.0.24 on a table takes only a code of its own version, and every line has a 2525D table, so one
 * wire form draws everywhere. 5.8 draws `11` through its 2525D provider, whose art matches APP-6D's for every symbol ODMain
 * has built in. Go back to [CANONICAL_VERSION] only when no ATAK build in use lacks an APP-6D provider (5.6.0.24 to
 * 5.6.0.26 and 5.7.0.17 phones would go plain).
 */
const val ATAK_TABLE_VERSION = 11

// APP-6D and 2525D share one layout and differ in the version digits only.
private val VERSIONS = setOf("10", "11")

private fun isCode(text: String) = text.length == 20 && text.all { it in '0'..'9' }

/**
 * The 20-digit code [code] with [version] as its first two digits, [ATAK_TABLE_VERSION] for what goes to ATAK: its
 * 5.6.0.24 and later symbol tables take no other version, not the one beside it either. Anything that is not a 20-digit
 * code of version 10 or 11 is returned as it is.
 */
fun toAtakForm(
    code: String,
    version: Int,
): String {
    require(version in 10..99) { "a version is two digits" }
    return if (isCode(code) && code.substring(0, 2) in VERSIONS) "$version${code.substring(2)}" else code
}

/** [code] as ODMain keeps it: version [CANONICAL_VERSION]. Anything that is not a 20-digit code of version 10 or 11 stays. */
fun toCanonical(code: String): String = toAtakForm(code, CANONICAL_VERSION)
