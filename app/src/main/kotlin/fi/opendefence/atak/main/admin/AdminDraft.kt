package fi.opendefence.atak.main.admin

import fi.opendefence.atak.main.config.DraftStore
import fi.opendefence.atak.main.core.config.Draft
import fi.opendefence.atak.main.core.config.Setup

/**
 * The admin's unpublished setup, which the ORBAT builder, the favourites editor and Import share: every change is one
 * Undo step, saved at once in ODMain's private files. Until the admin changes something there is none, and it reads
 * as the setup in use. One with no changes of its own follows the setup in use ([Draft.follow]).
 */
internal class AdminDraft(
    private val store: DraftStore,
    private val inUse: () -> Setup,
    lost: () -> Unit,
) {
    private var saved: Draft? = store.load(lost)

    // The setup in use that [saved] last followed: following it again changes nothing.
    private var followed: Setup? = null

    /** The draft as it stands, after following the setup in use. */
    val draft: Draft
        get() {
            val inUse = inUse()
            if (inUse !== followed) saved?.let { now -> now.follow(inUse).takeIf { it !== now }?.let(::save) }
            followed = inUse
            return saved ?: Draft(inUse.meta?.version ?: 0, inUse)
        }

    /** How many changes the draft holds over the setup in use. */
    fun changes(): Int = draft.changes(inUse())

    /** [next] as the draft, one more Undo step, unless it changes nothing. Whether that is saved. */
    fun change(next: Setup): Boolean {
        val now = draft
        val edited = now.edit(next)
        return edited === now || save(edited)
    }

    /** One step back, when there is one. Whether that is saved. */
    fun undo(): Boolean = draft.undo()?.let(::save) ?: true

    // [next], marked if it is the setup in use, saved.
    private fun save(next: Draft): Boolean {
        val inUse = inUse()
        val draft = next.follow(inUse)
        saved = draft
        followed = inUse
        return store.save(draft)
    }
}
