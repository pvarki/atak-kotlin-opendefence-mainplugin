package fi.opendefence.atak.main.core.symbol

/**
 * The version digits of the 20-digit codes ODMain keeps and exchanges: APP-6D's `10`. Files, favourites, setups, hand-offs
 * and the Inbox carry this form, and older builds read only it.
 */
const val CANONICAL_VERSION = 10

// APP-6D and 2525D share one layout and differ in the version digits only.
private val VERSIONS = setOf("10", "11")

private fun isCode(text: String) = text.length == 20 && text.all { it in '0'..'9' }

/**
 * The 20-digit code [code] with [version] as its first two digits, where [version] is the version of the symbol table
 * the ATAK on this phone resolves its codes through: ATAK's symbol tables take no other version, and since 5.6.0.24 not
 * the one beside it either. Anything that is not a 20-digit code of version 10 or 11 is returned as it is.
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
