package fi.opendefence.atak.main.core.orbat

/** One way an ORBAT differs from an older one, by unit id: a line of what is not sent yet, or of what a publish does. */
data class OrbatChange(
    val kind: Kind,
    val id: String,
    /** The unit's label in the newer ORBAT; for [Kind.REMOVED], in the older one. */
    val label: String,
    /**
     * How many units under it: added with it, for [Kind.ADDED]; removed with it, for [Kind.REMOVED]; else under it now.
     */
    val under: Int,
    /** Its label in the older ORBAT, for [Kind.MOVED] and [Kind.RENAMED]. */
    val was: String? = null,
) {
    enum class Kind { ADDED, REMOVED, MOVED, RENAMED, RETYPED, RESIZED }
}

/**
 * How this ORBAT differs from [old], in the order of [OrbatChange.Kind], each kind in list order. A unit added or
 * removed with the unit above it is counted in that unit's [OrbatChange.under], not listed. A unit can change in
 * several ways, each listed. No change, no line: the same list again gives none.
 */
fun Orbat.diff(old: Orbat): List<OrbatChange> {
    val added = units.filter { old.unit(it.id) == null }
    val removed = old.units.filter { unit(it.id) == null }
    val addedIds = added.mapTo(HashSet()) { it.id }
    val removedIds = removed.mapTo(HashSet()) { it.id }
    val kept = units.mapNotNull { unit -> old.unit(unit.id)?.let { it to unit } }
    val changes = mutableListOf<OrbatChange>()
    added.filter { it.parent !in addedIds }.forEach { unit ->
        changes.add(OrbatChange(OrbatChange.Kind.ADDED, unit.id, label(unit), subordinates(unit.id).count { it.id in addedIds }))
    }
    removed.filter { it.parent !in removedIds }.forEach { unit ->
        changes.add(
            OrbatChange(OrbatChange.Kind.REMOVED, unit.id, old.label(unit), old.subordinates(unit.id).count { it.id in removedIds }),
        )
    }
    for (kind in listOf(OrbatChange.Kind.MOVED, OrbatChange.Kind.RENAMED, OrbatChange.Kind.RETYPED, OrbatChange.Kind.RESIZED)) {
        for ((was, now) in kept) {
            val differs =
                when (kind) {
                    OrbatChange.Kind.MOVED -> was.parent != now.parent
                    OrbatChange.Kind.RENAMED -> was.designation != now.designation
                    OrbatChange.Kind.RETYPED -> was.symbol.copy(echelon = now.symbol.echelon) != now.symbol
                    else -> was.symbol.echelon != now.symbol.echelon
                }
            val before = old.label(was).takeIf { kind == OrbatChange.Kind.MOVED || kind == OrbatChange.Kind.RENAMED }
            if (differs) changes.add(OrbatChange(kind, now.id, label(now), subordinates(now.id).size, before))
        }
    }
    return changes
}

/**
 * How many changes this ORBAT holds over [old]: the lines of [diff], or one when it has none but the units are in
 * another order, which every picker shows.
 */
fun Orbat.changeCount(old: Orbat): Int {
    val lines = diff(old).size
    return if (lines == 0 && units != old.units) 1 else lines
}
