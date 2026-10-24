package fi.opendefence.atak.main.core.config

import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.zip.ZipInputStream

/** What a tool-profile download held: the [setup] every phone takes from it, or null; and how many files were [unreadable]. */
data class Download(
    val setup: Setup?,
    val unreadable: Int,
)

/**
 * The published setup in TAK's tool-profile download, a zip that holds each file of the profile as `file<N>/<name>`.
 * The zip is untrusted input, read in memory and never written to disk: at most [OwnProfile.MAX_ENTRIES] entries and
 * [OwnProfile.MAX_ZIP] bytes in all, unpacked included, each at most [OwnProfile.MAX_SETUP]. Only ODMain's own file
 * counts, read as strictly as any setup; another file is skipped, but counts against the caps.
 */
object SetupBundle {
    private val ENTRY = Regex("file[0-9]{1,9}/" + Regex.escape(OwnProfile.FILE))

    /**
     * The setup in [zip] that [SetupInbox.ORDER] puts first, or null when the zip breaks a cap or is damaged. Bytes with
     * no zip entry in them hold no setup.
     */
    fun pick(zip: ByteArray): Download? {
        if (zip.size > OwnProfile.MAX_ZIP) return null
        val found = mutableListOf<Setup>()
        var unreadable = 0
        var entries = 0
        var total = 0L
        try {
            ZipInputStream(ByteArrayInputStream(zip)).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    if (++entries > OwnProfile.MAX_ENTRIES) return null
                    val bytes = Capped.read(input, OwnProfile.MAX_SETUP) ?: return null
                    total += bytes.size
                    if (total > OwnProfile.MAX_ZIP) return null
                    if (entry.isDirectory || !ENTRY.matches(entry.name)) continue
                    val setup = Capped.utf8(bytes)?.let(Setup::parse)?.takeIf { it.meta != null }
                    if (setup == null) unreadable++ else found += setup
                }
            }
        } catch (_: IOException) {
            return null // a damaged zip: ZipException is one
        } catch (_: IllegalArgumentException) {
            return null // an entry name that is not UTF-8
        }
        return Download(found.maxWithOrNull(SetupInbox.ORDER), unreadable)
    }
}
