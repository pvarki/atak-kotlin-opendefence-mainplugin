package fi.opendefence.atak.main.core.orbat

/** What an edit of an [Orbat] gives: the new ORBAT, or why there is none, so the admin can be told. */
sealed interface Edit {
    /**
     * The edit, applied: [orbat] is the new ORBAT and [id] the unit it was about. When the edit gave the unit another
     * name than it had or was asked for, because a sibling has that one, [renamedFrom] is that name.
     */
    data class Ok(
        val orbat: Orbat,
        val id: String,
        val renamedFrom: String? = null,
    ) : Edit

    /** Nothing changed, for [reason]. */
    data class Refused(
        val reason: Reason,
    ) : Edit

    enum class Reason {
        /** It would take the ORBAT past [Orbat.MAX_UNITS]. */
        FULL,

        /** A name that is not a label: empty, over 24 characters, a `|`, a control or format character, an emoji. */
        BAD_LABEL,

        /** A unit beside it already has that name, in any case. */
        DUPLICATE_NAME,

        /** A unit under itself or under one of its own units. */
        CYCLE,

        /** No unit has that id, or the parent does not. */
        NO_SUCH_UNIT,

        /** A symbol that is not a friendly land unit: only those have a size. */
        NOT_FRIENDLY,
    }
}
