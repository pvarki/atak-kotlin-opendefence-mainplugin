package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.changeCount

/**
 * An admin's unpublished edits: the [setup] as it stands, the accepted list it started from, up to [MAX_UNDO] earlier
 * states to step back to, and whether it matched the list in use. It lives in ODMain's private files and is read back
 * as untrusted text.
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
    /** Whether [setup] was the list in use when last saved: then it holds no changes of its own. */
    val synced: Boolean,
) {
    constructor(baseVersion: Long, setupId: String?, setup: Setup) : this(baseVersion, setupId, bare(setup), emptyList(), false)

    init {
        require(baseVersion in 0..SetupMeta.MAX_NUMBER) { "the base version is 0 to 18 digits" }
        require(setupId == null || SetupMeta.SETUP_ID.matches(setupId)) { "the setup id is 8 of a-z0-9" }
        require(undos.size <= MAX_UNDO) { "at most $MAX_UNDO undo steps" }
    }

    /** With [next] as the setup and this one as an undo step, the oldest step dropped past [MAX_UNDO]; no change, no step. */
    fun edit(next: Setup): Draft {
        val bare = bare(next)
        return if (bare == setup) this else Draft(baseVersion, setupId, bare, (undos + setup).takeLast(MAX_UNDO), false)
    }

    /** One step back, or null when there is none. */
    fun undo(): Draft? = undos.lastOrNull()?.let { Draft(baseVersion, setupId, it, undos.dropLast(1), false) }

    /** This draft, marked as [synced] or not; the same draft when that changes nothing. */
    fun synced(synced: Boolean): Draft = if (synced == this.synced) this else Draft(baseVersion, setupId, setup, undos, synced)

    /**
     * This draft against [inUse], the ORBAT this device uses, before it is shown or saved. One with no change over
     * [inUse] is marked [synced], whatever brought it there. One marked synced that [inUse] has moved past since, by an
     * import or a data package, takes [inUse] as one more undo step: it held no changes of its own to keep. One with
     * changes of its own stays as it is.
     */
    fun follow(inUse: Orbat): Draft =
        when {
            setup.orbat.changeCount(inUse) == 0 -> synced(true)
            synced -> edit(Setup(inUse, setup.palettes, null)).synced(true)
            else -> this
        }

    /** As text, which [parse] reads back to the same draft: a header line, then the setup and each undo step. */
    fun format(): String {
        val header = "$FORMAT|$baseVersion|${setupId.orEmpty()}|${if (synced) SYNCED else ""}"
        return (listOf(header, setup.format()) + undos.map { it.format() }).joinToString("\n")
    }

    companion object {
        const val MAX_UNDO = 30

        private const val FORMAT = "1"
        private const val SYNCED = "s"
        private const val MAX_TEXT = (MAX_UNDO + 1) * Setup.MAX_TEXT

        private fun bare(setup: Setup) = if (setup.meta == null) setup else Setup(setup.orbat, setup.palettes, null)

        /** What [format] wrote, or null for anything else: every setup in it is read as strictly as a published one. */
        fun parse(text: String?): Draft? {
            if (text == null || text.length > MAX_TEXT) return null
            val lines = text.split('\n')
            // A header of three columns is from before the draft said whether it was in use.
            val header = ConfigText.columns(lines.first(), 4) ?: ConfigText.columns(lines.first(), 3)?.plus("") ?: return null
            val (format, base, id, synced) = header
            val valid =
                format == FORMAT && SetupMeta.NUMBER.matches(base) && (id.isEmpty() || SetupMeta.SETUP_ID.matches(id)) &&
                    (synced.isEmpty() || synced == SYNCED)
            if (!valid) return null
            // Each setup's text begins with the ORBAT's key, which no line inside one can be.
            val setups = mutableListOf<MutableList<String>>()
            for (line in lines.drop(1)) {
                if (line == PrefFile.ORBAT) setups.add(mutableListOf())
                (setups.lastOrNull() ?: return null).add(line)
            }
            if (setups.isEmpty() || setups.size > MAX_UNDO + 1) return null
            val parsed = setups.map { Setup.fromCanonical(it, null) ?: return null }
            return Draft(base.toLong(), id.ifEmpty { null }, parsed.first(), parsed.drop(1), synced == SYNCED)
        }
    }
}
