package fi.opendefence.atak.main.config

import com.atakmap.android.maps.MapView
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/** ODMain's file [name] in ATAK's private files, `odmain/`, where a preference import cannot write. */
internal fun privateFile(name: String): File = File(File(MapView.getMapView().context.filesDir, FOLDER), name)

/**
 * [file]'s text, or null when it has more than [max] bytes: it is never read past its cap, even when it grows while
 * read. Throws [IOException] when it cannot be read.
 */
internal fun readCapped(
    file: File,
    max: Int,
): String? {
    val size = file.length()
    if (size > max) return null
    return FileInputStream(file).use { input ->
        val bytes = ByteArray(size.toInt() + 1)
        var total = 0
        while (total < bytes.size) {
            val read = input.read(bytes, total, bytes.size - total)
            if (read < 0) break
            total += read
        }
        if (total > size) null else String(bytes, 0, total, Charsets.UTF_8)
    }
}

/**
 * Writes [bytes] aside, synced to disk, and renames them over [file] when whole, so a crash or a flat battery leaves the
 * old file or the new one, never part of one. Whether it was written.
 */
internal fun writeWhole(
    file: File,
    bytes: ByteArray,
): Boolean {
    val temp = File(file.parentFile, file.name + TEMP)
    val saved =
        try {
            file.parentFile?.mkdirs()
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

private const val FOLDER = "odmain"
private const val TEMP = ".tmp"
