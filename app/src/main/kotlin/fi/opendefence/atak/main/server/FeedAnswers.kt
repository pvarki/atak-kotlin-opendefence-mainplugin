package fi.opendefence.atak.main.server

import fi.opendefence.atak.main.core.config.JsonDepth
import fi.opendefence.atak.main.core.send.ChangeFacts
import fi.opendefence.atak.main.core.send.FeedDirectory
import fi.opendefence.atak.main.core.send.FeedFacts
import fi.opendefence.atak.main.core.send.FeedHistory
import fi.opendefence.atak.main.core.send.FeedSubscribers
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * TAK's feed answers, `{"type":…,"data":[…]}`, read by allow-list into plain facts for :core
 * to check, as ProfileAnswers reads the profile's. TAK leaves `data` out when its controller failed, so an answer
 * without it is not as expected, never "none". Only the fields named here are read: never a feed's items, files,
 * groups or description, nor a change's title or log entry. The bodies are untrusted and capped, and org.json reads one
 * only once JsonDepth found it shallow. Each gives the facts and the length of `data`, or null.
 */
internal object FeedAnswers {
    /**
     * The open feed list, `{"type":"Mission","data":[…]}`: the first [FeedDirectory.MAX_READ] feeds; of a default role,
     * only its type.
     */
    fun feeds(body: ByteArray?): Pair<List<FeedFacts>, Int>? {
        val data = data(body, "Mission") ?: return null
        val facts =
            List(minOf(data.length(), FeedDirectory.MAX_READ)) { i ->
                val m = data.optJSONObject(i)
                val role = m?.optJSONObject("defaultRole")?.text("type")
                FeedFacts(m?.text("name"), m?.text("guid"), m?.text("tool"), m?.opt("passwordProtected") as? Boolean, role)
            }
        return facts to data.length()
    }

    /**
     * A feed's history, `{"type":"MissionChange","data":[…]}`: the first [FeedHistory.MAX_ROWS] rows, newest first
     * as TAK sends them.
     */
    fun changes(body: ByteArray?): Pair<List<ChangeFacts>, Int>? {
        val data = data(body, "MissionChange") ?: return null
        val facts =
            List(minOf(data.length(), FeedHistory.MAX_ROWS)) { i ->
                val m = data.optJSONObject(i)
                val details = m?.optJSONObject("details")
                val location = details?.optJSONObject("location")
                ChangeFacts(
                    type = m?.text("type"),
                    contentUid = m?.text("contentUid"),
                    creatorUid = m?.text("creatorUid"),
                    missionName = m?.text("missionName"),
                    missionGuid = m?.text("missionGuid"),
                    serverTime = m?.text("serverTime"),
                    detailsType = details?.text("type"),
                    detailsCallsign = details?.text("callsign"),
                    resource = m?.opt("contentResource") is JSONObject,
                    lat = location?.number("lat"),
                    lon = location?.number("lon"),
                )
            }
        return facts to data.length()
    }

    /**
     * A feed's subscribers, `{"type":"MissionSubscription","data":[…]}`: up to [FeedSubscribers.MAX] entries, null
     * where not a string.
     */
    fun subscribers(body: ByteArray?): Pair<List<String?>, Int>? {
        val data = data(body, "MissionSubscription") ?: return null
        return List(minOf(data.length(), FeedSubscribers.MAX)) { data.opt(it) as? String } to data.length()
    }

    // The `data` array of a [type] answer, or null.
    private fun data(
        body: ByteArray?,
        type: String,
    ): JSONArray? =
        try {
            JsonDepth
                .text(body)
                ?.let(::JSONObject)
                ?.takeIf { it.opt("type") == type }
                ?.opt("data") as? JSONArray
        } catch (_: JSONException) {
            null
        }

    // A string field, or null when it is missing, JSON null or not a string.
    private fun JSONObject.text(key: String): String? = opt(key) as? String

    // A number field, or null when it is missing, JSON null or not a number.
    private fun JSONObject.number(key: String): Double? = (opt(key) as? Number)?.toDouble()
}
