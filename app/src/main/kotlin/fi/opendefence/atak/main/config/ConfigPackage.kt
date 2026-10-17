package fi.opendefence.atak.main.config

import com.atakmap.coremap.filesystem.FileSystemUtils
import fi.opendefence.atak.main.core.config.PrefFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * The admin config as an ATAK data package, a zip of a manifest and a preference file, which Deploy App or ATAK's
 * Data Packages hand to the server's users; ATAK applies the preferences on import. Reading one back is reading
 * untrusted input: one preference file, size-limited, through [PrefFile.read]; nothing is extracted.
 */
internal object ConfigPackage {
    /** Where ATAK keeps what it exports, and where packages are looked for. */
    fun folders(): List<File> =
        listOfNotNull(
            FileSystemUtils.getItem(FileSystemUtils.EXPORT_DIRECTORY),
            FileSystemUtils.getItem(DATA_PACKAGES),
            FileSystemUtils.getRoot()?.parentFile?.let { File(it, DOWNLOADS) },
        )

    /** The zips in [folders], newest first. */
    fun candidates(): List<File> =
        folders()
            .flatMap { it.listFiles()?.toList().orEmpty() }
            .filter { it.isFile && it.name.endsWith(ZIP, ignoreCase = true) && it.length() <= MAX_ZIP }
            .sortedByDescending { it.lastModified() }
            .take(MAX_LISTED)

    /**
     * Writes [values] as a data package named for [stamp] into ATAK's export folder; the file, or null. It is written
     * aside and renamed when whole, so a failed export leaves no partial package and replaces none.
     */
    fun export(
        values: Map<String, String>,
        stamp: String,
    ): File? {
        val folder = FileSystemUtils.getItem(FileSystemUtils.EXPORT_DIRECTORY).apply { mkdirs() }
        val file = File(folder, "ODMain_Config_$stamp$ZIP")
        val temp = File(folder, file.name + TEMP)
        val written =
            try {
                ZipOutputStream(temp.outputStream()).use { zip ->
                    zip.putNextEntry(ZipEntry(MANIFEST))
                    zip.write(PrefFile.manifest("odmain-config-$stamp", "ODMain config $stamp").toByteArray())
                    zip.closeEntry()
                    zip.putNextEntry(ZipEntry(PrefFile.ENTRY))
                    zip.write(PrefFile.write(values).toByteArray())
                    zip.closeEntry()
                }
                temp.renameTo(file)
            } catch (_: IOException) {
                false
            }
        if (!written) temp.delete()
        return file.takeIf { written }
    }

    /** The admin config in [file], or null if it is not an ODMain config package ODMain can trust. */
    fun read(file: File): Map<String, String>? =
        try {
            ZipFile(file).use { zip ->
                if (zip.size() > MAX_ENTRIES) return null
                val prefs = zip.entries().toList().filter { !it.isDirectory && it.name.endsWith(PREF, ignoreCase = true) }
                val entry = prefs.singleOrNull() ?: return null
                val text = zip.getInputStream(entry).use(::readCapped) ?: return null
                PrefFile.read(text)?.takeIf { it.isNotEmpty() }
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null // an entry name that is not UTF-8, as a zip from Windows can have
        }

    // At most MAX_PREF bytes, whatever the zip says the entry holds: a small file cannot unpack into a large one.
    private fun readCapped(input: InputStream): String? {
        val bytes = ByteArray(MAX_PREF + 1)
        var total = 0
        while (total < bytes.size) {
            val read = input.read(bytes, total, bytes.size - total)
            if (read < 0) break
            total += read
        }
        return if (total > MAX_PREF) null else String(bytes, 0, total, Charsets.UTF_8)
    }

    private const val ZIP = ".zip"
    private const val TEMP = ".tmp"
    private const val PREF = ".pref"
    private const val MANIFEST = "MANIFEST/manifest.xml"
    private const val DATA_PACKAGES = "tools/datapackage"
    private const val DOWNLOADS = "Download"
    private const val MAX_ZIP = 4L * 1024 * 1024
    private const val MAX_PREF = 256 * 1024
    private const val MAX_ENTRIES = 64
    private const val MAX_LISTED = 30
}
