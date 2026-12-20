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

// The CoT type's `a-<letter>-` is four characters, and a 2525D key is set (2), entity (6), sector 1 (2) and sector 2 (2).
private const val PREFIX_LENGTH = 4

// A type comes from any client, and the walk up its function costs a join per atom: no real type is near this long.
private const val MAX_TYPE_LENGTH = 128
private const val KEY_SET_END = 2
private const val KEY_ENTITY_END = 8
private const val KEY_SECTOR_ONE_END = 10
private const val KEY_END = 12

// The atoms after `a-<letter>-`, or null when the type has none, an empty one, or is too long to be a type.
private fun functionOf(type: String): List<String>? {
    if (type.length !in PREFIX_LENGTH + 1..MAX_TYPE_LENGTH || !type.startsWith("a-") || type[3] != '-') return null
    return type.substring(PREFIX_LENGTH).split('-').takeIf { atoms -> atoms.none { it.isEmpty() } }
}

// [prefix] is [of] or its atom-wise parent: `G-U-C` of `G-U-C-I`, not `G-U-C-A` of `G-U-C-I`.
private fun prefixOf(
    prefix: List<String>,
    of: List<String>,
): Boolean = prefix.size <= of.size && prefix.zip(of).all { (x, y) -> x == y }

// The sector modifier ODMain lists for [set], [sector] and [code], else none.
private fun sectorModifier(
    set: SymbolSet,
    sector: Sector,
    code: String,
): SectorModifier? = SectorModifier.entries.firstOrNull { it.set == set && it.sector == sector && it.code == code }

// The key of [function], else of its nearest parent that has one, stopping before a function that is [settled].
private fun nearestKey(
    function: List<String>,
    table: CotTypes,
    settled: (List<String>) -> Boolean,
): String? {
    var atoms = function
    while (atoms.isNotEmpty() && !settled(atoms)) {
        table.keyOf(atoms.joinToString("-"))?.let { return it }
        atoms = atoms.dropLast(1)
    }
    return null
}

// The identity digit, the 4th, that ODMain reads in place of each it does not: unknown for pending, friend for assumed
// friend, hostile for suspect, joker and faker.
private val READABLE = mapOf('0' to '1', '2' to '3', '5' to '6')

// [code] with the context and identity digits, its 3rd and 4th, of a reality code ODMain reads, as [parseSidc] takes it.
private fun readable(code: String): String {
    if (code.length != CODE_LENGTH) return code
    val identity = code[CONTEXT + 1]
    return code.substring(0, CONTEXT) + '0' + (READABLE[identity] ?: identity) + code.substring(CONTEXT + 2)
}

/**
 * [code] moved to [type]'s function and side, through ATAK's own 2525C to 2525D mapping [table]; null when nothing
 * changes. HQ's edit of a mark's type from infantry `a-h-G-U-C-I` to armour `a-f-G-U-C-A-T` makes ATAK draw a friendly
 * armour symbol, not a friendly infantry one. The symbol keeps its status, and its echelon, indicators and count where
 * its new symbol set carries them; its sector modifiers are the table's, those ODMain lists. A code of an exercise, a
 * pending, an assumed friend, a suspect, a joker or a faker moves its function too, and keeps its context and identity
 * digits until [type]'s side replaces them.
 *
 * The side follows [type] always, as the two-argument [followType] has it. The function follows only when [type] names
 * one that the symbol does not already say: the one the table gives the symbol or a parent of it, or a parent of the type
 * ODMain wrote before it read this table, which was the symbol set's alone (`G-U`). A function the table lacks is looked
 * up as its nearest parent that the table has, but never as one the symbol already says. Where the table does not name
 * the symbol at all, its function is only the set's and every function of the set is a more specific one, so none
 * follows. Where no function is found, the function is in a symbol set ODMain does not draw, the code is a control
 * measure or none ODMain reads, or [type] is too long to be one, only the side follows.
 */
fun followType(
    code: String,
    type: String,
    table: CotTypes,
): String? {
    val sided = followType(code, type)
    val function = functionOf(type) ?: return sided
    val symbol = parseSidc(readable(code))?.takeUnless { it.isControl } ?: return sided
    val mapped = table.of(symbol)
    val implied = (mapped ?: symbol.cotType).substring(PREFIX_LENGTH).split('-')
    val written = symbol.cotType.substring(PREFIX_LENGTH).split('-')
    // Where the table names the symbol, only a function that is a parent of its own or of the set's is not an
    // edit; where it does not, every function of the set is a more specific one, and none is followed.
    val settled = { atoms: List<String> ->
        prefixOf(atoms, implied) || prefixOf(atoms, written) ||
            (mapped == null && prefixOf(implied, atoms))
    }
    if (settled(function)) return sided
    val key = nearestKey(function, table, settled) ?: return sided
    val set = SymbolSet.entries.firstOrNull { it.sidc == key.substring(0, KEY_SET_END) && it != SymbolSet.CONTROL } ?: return sided
    val sectors =
        listOfNotNull(
            sectorModifier(set, Sector.ONE, key.substring(KEY_ENTITY_END, KEY_SECTOR_ONE_END)),
            sectorModifier(set, Sector.TWO, key.substring(KEY_SECTOR_ONE_END, KEY_END)),
        )
    val moved = symbol.withEntity(set, key.substring(KEY_SET_END, KEY_ENTITY_END)).copy(sectors = sectors.toSet())
    val atak = toAtakForm(moved.sidc, code.substring(0, 2).toInt())
    val kept = atak.substring(0, CONTEXT) + code.substring(CONTEXT, CONTEXT + 2) + atak.substring(CONTEXT + 2)
    return (followType(kept, type) ?: kept).takeIf { it != code }
}

/**
 * The symbol ATAK draws for the CoT [type] through its 2525C to 2525D mapping [table], present and with nothing else
 * set: its side from the letter `f`, `n`, `u` or `h`, its function's own line in the table, never a parent's. Null for
 * any other letter, a function the table has no line for, a control measure, or a key ODMain cannot draw. A type
 * carries no echelon, status or modifier.
 */
fun symbolOfType(
    type: String,
    table: CotTypes,
): MilSymbol? {
    val letter = type.takeIf { it.length > PREFIX_LENGTH && it.startsWith("a-") && it[3] == '-' }?.get(2) ?: return null
    val identity = Identity.entries.firstOrNull { it.cot == letter } ?: return null
    val function = functionOf(type) ?: return null
    val key = table.keyOf(function.joinToString("-")) ?: return null
    if (key.substring(0, KEY_SET_END) == SymbolSet.CONTROL.sidc) return null
    return parseSidc("100${identity.sidc}${key.substring(0, KEY_SET_END)}0000${key.substring(KEY_SET_END)}")
}
