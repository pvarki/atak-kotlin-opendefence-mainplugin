package fi.opendefence.atak.main.config

import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.config.OwnProfile
import fi.opendefence.atak.main.core.config.Setup
import java.io.IOException

/**
 * The setup this phone uses: the one it last accepted from the TAK server, else the built-in one. It is kept in ATAK's
 * private files, where a preference import cannot write, with the server's connect string: versions count per server,
 * so the first setup from another server is taken whatever its version. The file is read back as untrusted text.
 */
internal class SetupStore(
    private val log: PluginLog,
) {
    private val file = privateFile(NAME)
    private var stored: Pair<String, Setup>? = read()

    /** The setup in use. */
    val current: Setup get() = stored?.second ?: Setup.BUILT_IN

    /** The setup accepted from [server], or null: none yet, or the one in use came from another server. */
    fun accepted(server: String): Setup? = stored?.takeIf { it.first == server }?.second

    /** [setup], from [server], as the one in use from now on. Whether it was saved too. */
    fun accept(
        server: String,
        setup: Setup,
    ): Boolean {
        stored = server to setup
        return writeWhole(file, "$server\n${setup.format()}".toByteArray(Charsets.UTF_8))
    }

    // The server's connect string on the first line, then a published setup; anything else is no setup.
    private fun read(): Pair<String, Setup>? {
        if (!file.isFile) return null
        val text =
            try {
                readCapped(file, MAX_BYTES)
            } catch (_: IOException) {
                null
            }
        val server = text?.substringBefore('\n')?.takeIf { it.length in 1..MAX_SERVER && '\n' in text }
        val setup = server?.let { Setup.parse(text.substringAfter('\n')) }?.takeIf { it.meta != null }
        if (setup == null) log.audit("the setup in use could not be read; the built-in one applies until the server sends one")
        return setup?.let { server to it }
    }

    private companion object {
        const val NAME = "setup.txt"
        const val MAX_SERVER = 256
        const val MAX_BYTES = OwnProfile.MAX_SETUP + MAX_SERVER + 1
    }
}
