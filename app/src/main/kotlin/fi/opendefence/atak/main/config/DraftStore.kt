package fi.opendefence.atak.main.config

import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.config.Draft
import java.io.File
import java.io.IOException

/**
 * The admin's unpublished draft, in ATAK's private files, where a preference import cannot write. It is saved after
 * every change and read back as untrusted text. A draft that cannot be read is never overwritten without a word: the
 * builder starts a fresh one and says so.
 */
internal class DraftStore(
    private val log: PluginLog,
) {
    private val file = privateFile(NAME)
    private var kept = false // a draft that could not be read stays, and nothing is saved over it

    /**
     * The saved draft, or null when there is none or it cannot be read; then [lost] runs. A file too large, damaged,
     * of another format version or not ODMain's is put aside as draft.txt.bad-<epoch ms>, never over one put aside
     * before; one that could not be read at all, or not put aside, stays, and nothing is saved over it until ODMain
     * starts again.
     */
    fun load(lost: () -> Unit): Draft? {
        if (!file.isFile) return null
        val text =
            try {
                readCapped(file, MAX_BYTES)
            } catch (_: IOException) {
                kept = true
                log.audit("admin draft could not be read; it is kept, and changes are not saved")
                lost()
                return null
            }
        val draft = Draft.parse(text)
        if (draft == null) {
            val target = File(file.parentFile, "$NAME$BAD-${System.currentTimeMillis()}")
            val aside = !target.exists() && file.renameTo(target)
            if (aside) {
                log.audit("admin draft unreadable; put aside, a fresh one starts")
            } else {
                kept = true
                log.audit("admin draft unreadable and not put aside; it is kept, and changes are not saved")
            }
            lost()
        }
        return draft
    }

    /**
     * Writes [draft] aside, on disk, and renames it into place when whole, so a crash or a flat battery leaves the old
     * draft or the new one, never part of one. Whether it was saved.
     */
    fun save(draft: Draft): Boolean {
        if (kept) return false
        val bytes = draft.format().toByteArray(Charsets.UTF_8)
        return bytes.size <= MAX_BYTES && writeWhole(file, bytes) // a larger one could not be read back
    }

    private companion object {
        const val NAME = "draft.txt"
        const val BAD = ".bad"

        // Room for any draft of 500-unit lists, its 30 undo steps included, in Finnish letters: about 2.3 MiB.
        const val MAX_BYTES = 4 * 1024 * 1024
    }
}
