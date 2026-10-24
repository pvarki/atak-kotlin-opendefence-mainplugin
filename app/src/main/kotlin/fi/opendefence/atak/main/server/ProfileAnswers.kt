package fi.opendefence.atak.main.server

import fi.opendefence.atak.main.core.config.JsonDepth
import fi.opendefence.atak.main.core.config.ProfileFacts
import fi.opendefence.atak.main.core.config.ProfileFile
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * TAK's profile API answers, `{"data": …}`, read into plain facts for :core to judge. The bodies are untrusted and
 * already capped, and org.json reads one only once JsonDepth found it shallow; anything not as expected, a field of
 * another JSON type included, reads as null, an id as 0 and `active` as false: nothing is coerced.
 */
internal object ProfileAnswers {
    /** A profile: `GET /api/device/profile/{name}`. */
    fun profile(body: ByteArray?): ProfileFacts? {
        val data = root(body)?.optJSONObject(DATA) ?: return null
        val groups = data.optJSONArray("groups") ?: JSONArray()
        return ProfileFacts(
            id = id(data),
            name = text(data, NAME),
            active = data.opt("active") as? Boolean ?: false,
            type = text(data, "type"),
            tool = text(data, "tool"),
            groups = (0 until groups.length()).map { groups.opt(it) as? String ?: "" },
        )
    }

    /** The new file's id: `PUT /api/device/profile/{name}/file`. */
    fun added(body: ByteArray?): Long? =
        root(body)
            ?.optJSONObject(DATA)
            ?.let(::id)
            ?.takeIf { it > 0 }

    /** A profile's files: `GET /api/device/profile/{name}/files`. */
    fun files(body: ByteArray?): List<ProfileFile>? {
        val data = root(body)?.optJSONArray(DATA) ?: return null
        return (0 until data.length()).mapNotNull { i -> data.optJSONObject(i)?.let { ProfileFile(id(it), text(it, NAME)) } }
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

    // An id: a JSON integer, else 0, never a string or a fraction read as one.
    private fun id(json: JSONObject): Long {
        val value = json.opt(ID)
        return (value as? Int)?.toLong() ?: value as? Long ?: 0
    }

    private const val DATA = "data"
    private const val ID = "id"
    private const val NAME = "name"
}
