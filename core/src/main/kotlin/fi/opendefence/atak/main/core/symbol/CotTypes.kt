package fi.opendefence.atak.main.core.symbol

/**
 * The CoT types ATAK itself gives APP-6D symbols, read from its own 2525C to 2525D mapping (`ms2525cd-mapping.csv` in
 * ATAK's assets), so a client that reads only a mark's type, not its `__milicon`, draws the closest 2525C symbol: a
 * reconnaissance drone is `a-h-A-M-F-Q-R`, not a bare `a-h-A-M-F-Q`. ODMain ships none of the table: it is read from the
 * ATAK it runs in.
 */
class CotTypes private constructor(
    // 2525D key (set, entity, sector 1 and sector 2 modifiers, 12 digits) to the CoT type after `a-<affiliation>-`.
    private val types: Map<String, String>,
) {
    /** How many symbols the table names. */
    val size: Int get() = types.size

    /**
     * [symbol]'s CoT type: its entity with both its sector modifiers, else with its sector 1 one, else alone; null for a
     * control measure, which ODMain draws as a point, or a symbol the table does not name.
     */
    fun of(symbol: MilSymbol): String? {
        if (symbol.set == SymbolSet.CONTROL) return null
        val one = symbol.sectors.firstOrNull { it.sector == Sector.ONE }?.code ?: NONE
        val two = symbol.sectors.firstOrNull { it.sector == Sector.TWO }?.code ?: NONE
        val base = symbol.set.sidc + symbol.entity
        val type = types[base + one + two] ?: types[base + one + NONE] ?: types[base + NONE + NONE] ?: return null
        return "a-${symbol.identity.cot}-$type"
    }

    companion object {
        private const val NONE = "00"
        private const val KEY_LENGTH = 12
        private const val ENTITY_KEY_LENGTH = 8
        private const val FUNCTION_START = 4
        private const val FUNCTION_END = 10
        private const val MAX_CHARS = 1_000_000

        /** An empty table: every symbol keeps ODMain's own type. */
        val NONE_KNOWN = CotTypes(emptyMap())

        /**
         * The table in [csv], ATAK's `C Code,D code` lines: each warfighting 2525C code (scheme S) whose 2525D code
         * has 8, 11 or 12 digits. Where two 2525C codes share one 2525D code, the more specific one wins. Any other line
         * is skipped, and a table over a megabyte is none; it never throws.
         */
        fun parse(csv: String): CotTypes {
            if (csv.length > MAX_CHARS) return NONE_KNOWN
            val types = mutableMapOf<String, String>()
            csv.lineSequence().forEach { line ->
                val (c, d) = line.split(',').map { it.trim() }.takeIf { it.size == 2 } ?: return@forEach
                val key = key(d) ?: return@forEach
                val type = type(c) ?: return@forEach
                val old = types[key]
                if (old == null || type.length > old.length) types[key] = type
            }
            return CotTypes(types)
        }

        // A 2525D code as 12 digits: set, entity, sector 1, sector 2. The table drops a set's leading zero, and gives
        // some codes as set and entity alone.
        private fun key(d: String): String? {
            if (d.isEmpty() || !d.all { it in '0'..'9' }) return null
            return when (d.length) {
                ENTITY_KEY_LENGTH -> d + NONE + NONE
                KEY_LENGTH - 1 -> "0$d"
                KEY_LENGTH -> d
                else -> null
            }
        }

        // `SUAPMFQR--*****` to `A-M-F-Q-R`: the dimension, then each letter of the function id.
        private fun type(c: String): String? {
            if (c.length < FUNCTION_END || c[0] != 'S') return null
            val dimension = c[2].takeIf { it in 'A'..'Z' } ?: return null
            val function = c.substring(FUNCTION_START, FUNCTION_END).takeWhile { it in 'A'..'Z' || it in '0'..'9' }
            return function.fold(dimension.toString()) { type, letter -> "$type-$letter" }
        }
    }
}
