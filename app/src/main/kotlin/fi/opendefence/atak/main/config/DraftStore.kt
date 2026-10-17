package fi.opendefence.atak.main.config

import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.config.Draft
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * The admin's unpublished draft, in ATAK's private files, where a preference import cannot write. It is saved after
 * every change and read back as untrusted text. A draft that cannot be read is never overwritten without a word: the
 * builder starts a fresh one and says so.
 */
internal class DraftStore(
    private val log: PluginLog,
) {
    private val folder = File(MapView.getMapView().context.filesDir, FOLDER)
    private val file = File(folder, NAME)
    private var kept = false // a draft that could not be read stays, and nothing is saved over it

    /**
     * The saved draft, or null when there is none or it cannot be read; then [lost] runs. A file too large, damaged,
     * of another format version or not ODMain's is put aside as draft.txt.bad-<epoch ms>, never over one put aside
     * before; one that could not be read at all, or not put aside, stays, and nothing is saved over it until ODMain
     * starts again.
     */
    fun load(lost: () -> Unit): Draft? {
        if (!file.isFile) return null
        val size = file.length()
        val text =
            try {
                if (size > MAX_BYTES) null else FileInputStream(file).use { readExactly(it, size.toInt()) }
            } catch (_: IOException) {
                kept = true
                log.audit("admin draft could not be read; it is kept, and changes are not saved")
                lost()
                return null
            }
        val draft = Draft.parse(text)
        if (draft == null) {
            val target = File(folder, "$NAME$BAD-${System.currentTimeMillis()}")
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
        if (bytes.size > MAX_BYTES) return false // it could not be read back
        val temp = File(folder, NAME + TEMP)
        val saved =
            try {
                folder.mkdirs()
                FileOutputStream(temp).use { out ->
                    out.write(bytes)
                    out.fd.sync()
                }
                temp.renameTo(file)
            } catch (_: IOException) {
                false
            }
        if (!saved) temp.delete()
        return saved
    }

    // The [size] bytes the file had, as text; null if it has more by now, so it can never be read past its cap.
    private fun readExactly(
        input: FileInputStream,
        size: Int,
    ): String? {
        val bytes = ByteArray(size + 1)
        var total = 0
        while (total < bytes.size) {
            val read = input.read(bytes, total, bytes.size - total)
            if (read < 0) break
            total += read
        }
        return if (total > size) null else String(bytes, 0, total, Charsets.UTF_8)
    }

    private companion object {
        const val FOLDER = "odmain"
        const val NAME = "draft.txt"
        const val TEMP = ".tmp"
        const val BAD = ".bad"

        // Room for any draft of 500-unit lists, its 30 undo steps included, in Finnish letters: about 2.3 MiB.
        const val MAX_BYTES = 4 * 1024 * 1024
    }
}
