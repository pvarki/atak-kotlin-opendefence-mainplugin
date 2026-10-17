package fi.opendefence.atak.main.admin

import fi.opendefence.atak.main.core.orbat.Edit
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.Proposal

/** What the builder's sheets change: the draft's ORBAT, one Undo step at a time. */
internal interface DraftEdits {
    /** The draft's ORBAT as it is now: read it again after every change, never keep it. */
    val orbat: Orbat

    /** [edit] in the draft and saved, [said] the caption; a refusal says why instead. Whether it was made. */
    fun apply(
        edit: Edit,
        said: (Edit.Ok) -> String?,
    ): Boolean

    /** [proposal] under [parentId], all its units or none, outlined as new. */
    fun add(
        parentId: String,
        proposal: Proposal,
    )
}
