package fi.opendefence.atak.main.core.symbol

// The code's context and standard identity digits, its 3rd and 4th, for each CoT affiliation letter, as ATAK sets them when
// a marker's type changes. The context goes with the identity, so a reality type puts an exercise code back to reality.
private val PAIRS =
    mapOf(
        'p' to "00",
        'u' to "01",
        'a' to "02",
        'f' to "03",
        'n' to "04",
        's' to "05",
        'h' to "06",
        'g' to "10",
        'w' to "11",
        'm' to "12",
        'd' to "13",
        'l' to "14",
        'j' to "15",
        'k' to "16",
    )

private const val CODE_LENGTH = 20
private const val CONTEXT = 2

/**
 * [sidc] with the context and standard identity digits, its 3rd and 4th, of [type]'s affiliation letter, as ATAK sets them
 * when a marker's type changes, so a reality type puts an exercise code back to reality: `p` 00 pending, `u` 01 unknown,
 * `a` 02 assumed friend, `f` 03 friend, `n` 04 neutral, `s` 05 suspect, `h` 06 hostile, `g` 10 exercise pending,
 * `w` 11 exercise unknown, `m` 12 exercise assumed friend, `d` 13 exercise friend, `l` 14 exercise neutral, `j` 15 joker,
 * `k` 16 faker. Null when nothing changes: [sidc] is no 20-digit code, [type] is neither `a-<letter>` nor `a-<letter>-…`,
 * its letter is none of these, or the code has those digits already.
 */
fun followType(
    sidc: String,
    type: String,
): String? {
    if (sidc.length != CODE_LENGTH || !sidc.all { it in '0'..'9' }) return null
    val letter = type.takeIf { it.length >= 3 && it.startsWith("a-") && (it.length == 3 || it[3] == '-') }?.get(2) ?: return null
    val pair = PAIRS[letter] ?: return null
    if (sidc.substring(CONTEXT, CONTEXT + 2) == pair) return null
    return sidc.substring(0, CONTEXT) + pair + sidc.substring(CONTEXT + 2)
}
