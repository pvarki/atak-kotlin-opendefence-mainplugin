package fi.opendefence.atak.main.config

import com.atakmap.coremap.filesystem.FileSystemUtils
import fi.opendefence.atak.main.core.config.Capped
import fi.opendefence.atak.main.core.config.OwnProfile
import fi.opendefence.atak.main.core.config.Setup
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * An admin's template files: a setup as plain text, without a meta line, in ATAK's export folder. A file does nothing
 * on any phone by itself; Import only fills the admin's draft. Reading one is reading untrusted input: size-capped,
 * UTF-8 and as strict as any setup.
 */
internal object TemplateFiles {
    /** The text files in ATAK's export folder, newest first; each file's time is read once, not per comparison. */
    fun candidates(): List<File> =
        folder()
            .listFiles()
            ?.filter { it.isFile && it.name.endsWith(TXT, ignoreCase = true) && it.length() <= OwnProfile.MAX_SETUP }
            .orEmpty()
            .map { it to it.lastModified() }
            .sortedByDescending { it.second }
            .take(MAX_LISTED)
            .map { it.first }

    /**
     * Writes [setup], without its meta, as a template named for [stamp] in ATAK's export folder; the file, or null. It is
     * written aside and renamed when whole, so a failed export leaves no partial file and replaces none.
     */
    fun export(
        setup: Setup,
        stamp: String,
    ): File? {
        val folder = folder().apply { mkdirs() }
        val file = File(folder, "ODMain_Setup_$stamp$TXT")
        val temp = File(folder, file.name + TEMP)
        val written =
            try {
                FileOutputStream(temp).use { out ->
                    out.write(setup.copy(meta = null).format().toByteArray(Charsets.UTF_8))
                    out.fd.sync()
                }
                temp.renameTo(file)
            } catch (_: IOException) {
                false
            }
        if (!written) temp.delete()
        return file.takeIf { written }
    }

    /** The setup in [file], or null unless it is a template ODMain can read: one final line break is fine. */
    fun read(file: File): Setup? =
        try {
            FileInputStream(file)
                .use { Capped.read(it, OwnProfile.MAX_SETUP) }
                ?.let(Capped::utf8)
                ?.removeSuffix("\n")
                ?.let(Setup::parse)
                ?.takeIf { it.meta == null }
        } catch (_: IOException) {
            null
        }

    private fun folder(): File = FileSystemUtils.getItem(FileSystemUtils.EXPORT_DIRECTORY)

    private const val TXT = ".txt"
    private const val TEMP = ".tmp"
    private const val MAX_LISTED = 30
}
