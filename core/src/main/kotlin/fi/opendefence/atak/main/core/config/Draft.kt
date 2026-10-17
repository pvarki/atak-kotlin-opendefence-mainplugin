package fi.opendefence.atak.main.core.config

/**
 * An admin's unpublished edits: the [setup] as it stands, the accepted list it started from, and up to [MAX_UNDO]
 * earlier states to step back to. It lives in ODMain's private files and is read back as untrusted text.
 */
class Draft private constructor(
    /** The accepted list's version when the draft began, 0 for the built-in list: a publish is one more. */
    val baseVersion: Long,
    /** The accepted list's setup id, which every publish keeps; null until the first publish. */
    val setupId: String?,
    /** Without a meta: that is made at publish. */
    val setup: Setup,
    /** The earlier states, the oldest first. */
    val undos: List<Setup>,
) {
    constructor(baseVersion: Long, setupId: String?, setup: Setup) : this(baseVersion, setupId, bare(setup), emptyList())

    init {
        require(baseVersion in 0..SetupMeta.MAX_NUMBER) { "the base version is 0 to 18 digits" }
        require(setupId == null || SetupMeta.SETUP_ID.matches(setupId)) { "the setup id is 8 of a-z0-9" }
        require(undos.size <= MAX_UNDO) { "at most $MAX_UNDO undo steps" }
    }

    /** With [next] as the setup and this one as an undo step, the oldest step dropped past [MAX_UNDO]; no change, no step. */
    fun edit(next: Setup): Draft {
        val bare = bare(next)
        return if (bare == setup) this else Draft(baseVersion, setupId, bare, (undos + setup).takeLast(MAX_UNDO))
    }

    /** One step back, or null when there is none. */
    fun undo(): Draft? = undos.lastOrNull()?.let { Draft(baseVersion, setupId, it, undos.dropLast(1)) }

    /** As text, which [parse] reads back to the same draft: a header line, then the setup and each undo step. */
    fun format(): String =
        (listOf("$FORMAT|$baseVersion|${setupId.orEmpty()}", setup.format()) + undos.map { it.format() }).joinToString("\n")

    companion object {
        const val MAX_UNDO = 30

        private const val FORMAT = "1"
        private const val MAX_TEXT = (MAX_UNDO + 1) * Setup.MAX_TEXT

        private fun bare(setup: Setup) = if (setup.meta == null) setup else Setup(setup.orbat, setup.palettes, null)

        /** What [format] wrote, or null for anything else: every setup in it is read as strictly as a published one. */
        fun parse(text: String?): Draft? {
            if (text == null || text.length > MAX_TEXT) return null
            val lines = text.split('\n')
            val (format, base, id) = ConfigText.columns(lines.first(), 3) ?: return null
            val valid = format == FORMAT && SetupMeta.NUMBER.matches(base) && (id.isEmpty() || SetupMeta.SETUP_ID.matches(id))
            if (!valid) return null
            // Each setup's text begins with the ORBAT's key, which no line inside one can be.
            val setups = mutableListOf<MutableList<String>>()
            for (line in lines.drop(1)) {
                if (line == PrefFile.ORBAT) setups.add(mutableListOf())
                (setups.lastOrNull() ?: return null).add(line)
            }
            if (setups.isEmpty() || setups.size > MAX_UNDO + 1) return null
            val parsed = setups.map { Setup.fromCanonical(it, null) ?: return null }
            return Draft(base.toLong(), id.ifEmpty { null }, parsed.first(), parsed.drop(1))
        }
    }
}
