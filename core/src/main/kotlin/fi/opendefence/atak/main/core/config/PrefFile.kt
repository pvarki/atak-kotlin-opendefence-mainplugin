package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.symbol.Identity

/**
 * ODMain's admin config as an ATAK data package: a preference file ATAK applies on import, and the package's
 * manifest. Only ODMain's own keys go in and come out; a package is untrusted input, read strictly and never in part.
 */
object PrefFile {
    /** The ORBAT's key. */
    const val ORBAT = "odmain_orbat"

    /** Each identity's favourites key. */
    val FAVOURITES =
        mapOf(
            Identity.HOSTILE to "odmain_palette_enemy",
            Identity.UNKNOWN to "odmain_palette_unknown",
            Identity.NEUTRAL to "odmain_palette_neutral",
            Identity.FRIEND to "odmain_palette_friendly",
        )

    /**
     * The keys an admin sets for every user of the server: the favourites, the ORBAT and a published setup's meta line,
     * which goes last, as in [Setup.KEYS].
     */
    val ADMIN_KEYS = FAVOURITES.values.toList() + ORBAT + Setup.KEY

    /** The file's name in the package. */
    const val ENTRY = "ODMain_Config.pref"

    private const val PREFERENCES = "com.atakmap.app_preferences" // ATAK maps it to its default preferences on every flavour
    private const val MAX_TEXT = 256 * 1024
    private val KEY = Regex("odmain_[a-z_]{1,40}")
    private val ENTRY_TAG = Regex("""<entry\s+key="([^"]*)"\s+class="class java\.lang\.String">([^<]*)</entry>""")

    /** The preference file for [values], admin keys only, in ATAK's format. */
    fun write(values: Map<String, String>): String =
        buildString {
            append("<?xml version='1.0' standalone='yes'?>\n<preferences>\n")
            append("    <preference version=\"1\" name=\"").append(PREFERENCES).append("\">\n")
            for (key in ADMIN_KEYS) {
                val value = values[key] ?: continue
                append("        <entry key=\"").append(key).append("\" class=\"class java.lang.String\">")
                append(escape(value)).append("</entry>\n")
            }
            append("    </preference>\n</preferences>\n")
        }

    /**
     * The admin keys a preference file sets, or null if it is not one ODMain can trust: too long, setting an ODMain key
     * that is not an admin key, or carrying a meta line without the whole published setup it describes. Other keys
     * (ATAK's own) are ignored, and an admin key twice is refused.
     */
    fun read(xml: String): Map<String, String>? {
        if (xml.length > MAX_TEXT) return null
        val found = LinkedHashMap<String, String>()
        for (match in ENTRY_TAG.findAll(xml)) {
            val key = match.groupValues[1]
            if (!KEY.matches(key)) continue
            if (key !in ADMIN_KEYS || key in found) return null
            found[key] = unescape(match.groupValues[2]) ?: return null
        }
        return found.takeIf { Setup.KEY !in it || Setup.parseStrict(it) != null }
    }

    /** The data package's manifest, naming the preference file. */
    fun manifest(
        uid: String,
        name: String,
    ): String =
        """
        <MissionPackageManifest version="2">
          <Configuration>
            <Parameter name="uid" value="${escape(uid)}"/>
            <Parameter name="name" value="${escape(name)}"/>
          </Configuration>
          <Contents>
            <Content ignore="false" zipEntry="$ENTRY"/>
          </Contents>
        </MissionPackageManifest>
        """.trimIndent() + "\n"

    private fun escape(text: String): String =
        text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

    // The five XML escapes and nothing else: another entity means a file ODMain did not write.
    private fun unescape(text: String): String? {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c != '&') {
                out.append(c)
                i++
                continue
            }
            val end = text.indexOf(';', i)
            if (end < 0) return null
            out.append(ENTITIES[text.substring(i + 1, end)] ?: return null)
            i = end + 1
        }
        return out.toString()
    }

    private val ENTITIES = mapOf("amp" to '&', "lt" to '<', "gt" to '>', "quot" to '"', "apos" to '\'')
}
