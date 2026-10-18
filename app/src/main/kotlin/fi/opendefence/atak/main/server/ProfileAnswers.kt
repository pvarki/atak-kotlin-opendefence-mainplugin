package fi.opendefence.atak.main.server

import fi.opendefence.atak.main.core.config.JsonDepth
import fi.opendefence.atak.main.core.config.ProfileFacts
import fi.opendefence.atak.main.core.config.ProfileFile
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * TAK's profile API answers, `{"data": …}`, read into plain facts for :core to judge (ADMIN-CONFIG.md B3). The bodies
 * are untrusted and already capped, and org.json reads one only once JsonDepth found it shallow; anything not as
 * expected reads as null.
 */
internal object ProfileAnswers {
    /** A profile: `GET /api/device/profile/{name}`. */
    fun profile(body: ByteArray?): ProfileFacts? {
        val data = root(body)?.optJSONObject(DATA) ?: return null
        val groups = data.optJSONArray("groups") ?: JSONArray()
        return ProfileFacts(
            id = data.optLong(ID, 0),
            name = text(data, NAME),
            active = data.optBoolean("active", false),
            type = text(data, "type"),
            tool = text(data, "tool"),
            groups = (0 until groups.length()).map { groups.optString(it, "") },
        )
    }

    /** The new file's id: `PUT /api/device/profile/{name}/file`. */
    fun added(body: ByteArray?): Long? =
        root(body)
            ?.optJSONObject(DATA)
            ?.optLong(ID, 0)
            ?.takeIf { it > 0 }

    /** A profile's files: `GET /api/device/profile/{name}/files`. */
    fun files(body: ByteArray?): List<ProfileFile>? {
        val data = root(body)?.optJSONArray(DATA) ?: return null
        return (0 until data.length()).mapNotNull { i -> data.optJSONObject(i)?.let { ProfileFile(it.optLong(ID, 0), text(it, NAME)) } }
    }

    private fun root(body: ByteArray?): JSONObject? =
        try {
            JsonDepth.text(body)?.let(::JSONObject)
        } catch (_: JSONException) {
            null
        }

    // A string field, or null when it is missing, JSON null or not a string.
    private fun text(
        json: JSONObject,
        key: String,
    ): String? = json.opt(key) as? String

    private const val DATA = "data"
    private const val ID = "id"
    private const val NAME = "name"
}
