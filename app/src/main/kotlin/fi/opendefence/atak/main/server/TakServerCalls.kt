// Android marks its Apache client deprecated, and TakHttpClient.execute takes nothing else.
@file:Suppress("DEPRECATION")

package fi.opendefence.atak.main.server

import android.os.SystemClock
import com.atakmap.android.maps.MapView
import com.atakmap.comms.http.TakHttpClient
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.Tally
import fi.opendefence.atak.main.core.config.AdminAnswer
import fi.opendefence.atak.main.core.config.Capped
import fi.opendefence.atak.main.core.config.OwnProfile
import fi.opendefence.atak.main.core.config.ProfileApi
import fi.opendefence.atak.main.core.config.ProfileFacts
import fi.opendefence.atak.main.core.config.ProfileFile
import fi.opendefence.atak.main.core.config.ProfileReply
import fi.opendefence.atak.main.core.config.Published
import fi.opendefence.atak.main.core.config.SetupPublish
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.send.FeedDirectory
import fi.opendefence.atak.main.core.send.FeedHistory
import fi.opendefence.atak.main.core.send.FeedRead
import fi.opendefence.atak.main.core.send.FeedSubscribers
import fi.opendefence.atak.main.core.send.HistoryPage
import fi.opendefence.atak.main.core.send.ListedFeed
import fi.opendefence.atak.main.core.send.ReadOutcome
import org.apache.http.client.methods.HttpDelete
import org.apache.http.client.methods.HttpGet
import org.apache.http.client.methods.HttpPost
import org.apache.http.client.methods.HttpPut
import org.apache.http.client.methods.HttpRequestBase
import org.apache.http.entity.ByteArrayEntity
import org.apache.http.entity.StringEntity
import java.io.IOException
import java.net.URLEncoder

/**
 * ODMain's calls to the TAK server: the only class allowed ATAK's TAK HTTP client
 * (gradle/class-scan-exceptions-app.txt). It presents the user's TAK certificate, as TAK's own pages and Data Sync do.
 * - Fixed operations on constant paths, to the bound server only ([BoundServer]), over https. No parameter is a URL, a
 *   host or a name; the only path parts a parameter gives are a [ListedFeed]'s canonical UUID and 1 to 604800 seconds.
 *   The base is always [HTTPS] and no request header is ever read: ATAK's execute sets the stored server password as a
 *   Basic header on a request whose base is not https. Only review guards this.
 * - Every request: redirects off, the one-argument execute, a deadline for the whole exchange, the answer read up to
 *   a cap and aborted past it, all closed and shut down.
 * - Writes only for [publish], for an admin, to ODMain's own profile after checking it: its [ProfileApi] operations,
 *   which need the connection publish opens and which only [SetupPublish] calls, in its order.
 * - Reads feeds, for any user, GET only: the open feed list
 *   ([readableFeeds]), and for a feed that list gave on the bound server its change history ([feedChanges]) and
 *   whether this device subscribes to it ([isSubscribed]). :core checks the answers, which FeedAnswers reads.
 * - Synchronous: on [ServerWork]'s thread only. Nothing it sends or reads is logged, only counts; each write is, as an
 *   AUDIT line with its step, the ids and TAK's status, from [SetupPublish]. A listed feed's read TAK refused, and
 *   history rows naming another feed, are AUDIT-counted, at most a line a minute each.
 */
internal class TakServerCalls(
    private val bound: BoundServer,
    private val work: ServerWork,
    private val log: PluginLog,
) : ProfileApi<TakHttpClient> {
    private val tally = Tally()

    /** What TAK says when asked `GET /api/util/isAdmin` with this user's certificate. */
    fun isAdmin(): AdminAnswer {
        val target = bound.target() ?: return AdminAnswer.UNKNOWN
        val client = client(target) ?: return AdminAnswer.UNKNOWN
        return try {
            askAdmin(client)
        } catch (_: IOException) {
            AdminAnswer.UNKNOWN
        } finally {
            client.shutdown()
        }
    }

    /**
     * ODMain's tool profile as any phone gets it, `GET /api/device/profile/tool/odmain-setup`: a zip of its files, or
     * 204 when nothing is published. Null without a bound server or an answer.
     */
    fun fetchSetup(): Fetched? {
        val target = bound.target() ?: return null
        val client = client(target) ?: return null
        return try {
            val reply = fetch(client)
            Fetched(target.connectString, reply.status, reply.body)
        } catch (_: IOException) {
            null
        } finally {
            client.shutdown()
        }
    }

    /** What the tool-profile download gave: the [server] that answered, its [status] and the [zip], if any. */
    class Fetched(
        val server: String,
        val status: Int,
        val zip: ByteArray?,
    )

    /**
     * The open public feeds this user's groups reach, checked against the [known] feeds' lookalikes:
     * `GET /api/missions?passwordProtected=false&defaultRole=true&tool=public`. The only source of a [ListedFeed].
     */
    fun readableFeeds(known: Set<String>): FeedRead<FeedDirectory> {
        val target = bound.target() ?: return FeedRead(ReadOutcome.NO_SERVER)
        val read =
            read(target, READABLE_FEEDS, FeedDirectory.MAX_ANSWER) { body ->
                FeedAnswers.feeds(body)?.let { (facts, total) -> FeedDirectory.of(target.connectString, facts, total, known) }
            }
        val counts = read.value?.let { "${it.feeds.size} listed, ${it.refused} refused, ${it.notRead} not read" }
        log.info("feed list: ${counts ?: "failed, ${read.outcome}"}")
        return read
    }

    /**
     * [feed]'s changes over the last [secago] seconds,
     * `GET /api/missions/guid/{uuid}/changes?squashed=false&secago={1..604800}`, at most 7 days.
     */
    fun feedChanges(
        feed: ListedFeed,
        secago: Long,
    ): FeedRead<HistoryPage> {
        val target = listedOn(feed) ?: return FeedRead(ReadOutcome.NO_SERVER)
        val path = FEED + feed.guid + CHANGES + secago.coerceIn(1, FeedHistory.MAX_SECAGO)
        val read =
            read(target, path, FeedHistory.MAX_ANSWER) { body ->
                FeedAnswers.changes(body)?.let { (facts, total) -> FeedHistory.page(feed, facts, total, System.currentTimeMillis()) }
            }
        audit(read.outcome, read.value?.foreign ?: 0)
        return read
    }

    /**
     * Whether this device subscribes to [feed], `GET /api/missions/guid/{uuid}/subscriptions`. The subscribers' uids
     * are compared with this device's, then dropped: never kept or logged.
     */
    fun isSubscribed(feed: ListedFeed): FeedRead<Boolean> {
        val target = listedOn(feed) ?: return FeedRead(ReadOutcome.NO_SERVER)
        val self = MapView.getDeviceUid()?.takeIf(::isUid) ?: return FeedRead(ReadOutcome.FAILED)
        val read =
            read(target, FEED + feed.guid + SUBSCRIBERS, FeedSubscribers.MAX_ANSWER) { body ->
                FeedAnswers.subscribers(body)?.let { (uids, total) -> FeedSubscribers.has(uids, total, self) }
            }
        audit(read.outcome, 0)
        return read
    }

    // A listed open feed's read TAK refused, and history naming another feed: AUDIT, at most a line a minute of each;
    // a count held when its burst stopped goes out at the next read.
    private fun audit(
        outcome: ReadOutcome,
        foreign: Int,
    ) {
        val now = SystemClock.elapsedRealtime()
        if (outcome == ReadOutcome.REFUSED) tally.note(REFUSED, now)?.let { audit(REFUSED, it) }
        if (foreign > 0) tally.note(FOREIGN, now)?.let { audit(FOREIGN, it) }
        for ((kind, count) in tally.due(now)) audit(kind, count)
    }

    private fun audit(
        kind: String,
        count: Int,
    ) = log.audit(
        when (kind) {
            REFUSED -> "feed reads: TAK refused $count reads of listed open feeds"
            else -> "feed history: $count reads had rows naming another feed"
        },
    )

    // The bound server, when it is the one whose feed list gave [feed].
    private fun listedOn(feed: ListedFeed): BoundServer.Target? = bound.target()?.takeIf { it.connectString == feed.server }

    // One feed read: GET [path] on [target], the answer up to [cap], and [check]'s value of a 200's body, or MALFORMED.
    private fun <T> read(
        target: BoundServer.Target,
        path: String,
        cap: Int,
        check: (ByteArray?) -> T?,
    ): FeedRead<T> {
        val client = client(target) ?: return FeedRead(ReadOutcome.NO_ANSWER)
        return try {
            val reply = send(client, HttpGet(client.getUrl(path)), cap)
            val outcome = ReadOutcome.of(reply.status, reply.body)
            if (outcome != ReadOutcome.OK) return FeedRead(outcome)
            check(reply.body)?.let { FeedRead(ReadOutcome.OK, it) } ?: FeedRead(ReadOutcome.MALFORMED)
        } catch (_: IOException) {
            FeedRead(ReadOutcome.NO_ANSWER)
        } finally {
            client.shutdown()
        }
    }

    /**
     * For an admin, [setup] as the newest file of ODMain's own profile on [server], the connect string of the server it
     * was made from, while it is still the bound one: a setup made from one server's never goes to another. One
     * connection, in [SetupPublish]'s order: a fresh isAdmin; then ODMain's profile by name, created the first time,
     * repaired once if a field is off, and checked before any write; the upload; ODMain's own older copies deleted, by
     * ids from the profile's own files list; and the download any phone gets, read back for the caller to confirm.
     */
    fun publish(
        setup: ByteArray,
        server: String,
    ): Publish {
        if (setup.size > OwnProfile.MAX_SETUP) return Publish(Published.TOO_BIG)
        val target = bound.target()?.takeIf { it.connectString == server } ?: return Publish(Published.NO_SERVER)
        val client = client(target) ?: return Publish(Published.FAILED)
        return try {
            val done = SetupPublish(this, client, log).run(setup)
            Publish(done.outcome, target.connectString.takeIf { done.written }, done.readBack)
        } finally {
            client.shutdown()
        }
    }

    /** How a publish went: its [outcome], the [server] written to, and that server's download read back after it. */
    class Publish(
        val outcome: Published,
        val server: String? = null,
        val readBack: ByteArray? = null,
    )

    override fun isAdmin(client: TakHttpClient): AdminAnswer = answer { askAdmin(client) } ?: AdminAnswer.UNKNOWN

    override fun profile(client: TakHttpClient): ProfileReply<ProfileFacts>? =
        answer { send(client, HttpGet(client.getUrl(PROFILE)), OwnProfile.MAX_ANSWER).read(ProfileAnswers::profile) }

    override fun create(client: TakHttpClient): Int? =
        answer { send(client, HttpPost(client.getUrl(CREATE)), OwnProfile.MAX_ANSWER).status }

    override fun repair(
        client: TakHttpClient,
        id: Long,
    ): Int? =
        answer {
            val repair =
                HttpPut(client.getUrl(PROFILE)).apply {
                    entity = StringEntity(OwnProfile.putBody(id), UTF_8).apply { setContentType(JSON) }
                }
            send(client, repair, OwnProfile.MAX_ANSWER).status
        }

    override fun upload(
        client: TakHttpClient,
        setup: ByteArray,
    ): ProfileReply<Long>? =
        answer {
            val upload = HttpPut(client.getUrl(UPLOAD)).apply { entity = ByteArrayEntity(setup).apply { setContentType(OCTET) } }
            send(client, upload, OwnProfile.MAX_ANSWER, LONG_MS).read(ProfileAnswers::added)
        }

    override fun files(client: TakHttpClient): ProfileReply<List<ProfileFile>>? =
        answer { send(client, HttpGet(client.getUrl(FILES)), OwnProfile.MAX_ANSWER).read(ProfileAnswers::files) }

    override fun delete(
        client: TakHttpClient,
        id: Long,
    ): Int? = answer { send(client, HttpDelete(client.getUrl("$FILE/$id")), OwnProfile.MAX_ANSWER).status }

    override fun download(client: TakHttpClient): ProfileReply<ByteArray>? = answer { fetch(client).read { it } }

    // [call]'s value, or null when no answer came: the deadline aborted it, or the link failed.
    private inline fun <T> answer(call: () -> T): T? =
        try {
            call()
        } catch (_: IOException) {
            null
        }

    // The status, and [parse]'s value of a 200's body.
    private inline fun <T> Reply.read(parse: (ByteArray?) -> T?): ProfileReply<T> =
        ProfileReply(status, if (status == OK) parse(body) else null)

    private fun fetch(client: TakHttpClient): Reply {
        val uid = URLEncoder.encode(MapView.getDeviceUid().orEmpty(), UTF_8)
        return send(client, HttpGet(client.getUrl("$TOOL_PROFILE?clientUid=$uid")), OwnProfile.MAX_ZIP, LONG_MS)
    }

    private fun askAdmin(client: TakHttpClient): AdminAnswer {
        val reply = send(client, HttpGet(client.getUrl(IS_ADMIN)), OwnProfile.MAX_ANSWER)
        return AdminAnswer.of(reply.status, reply.body?.let(Capped::utf8))
    }

    // The status and, when there is one, the body. A body over its cap is an error, never read further.
    private class Reply(
        val status: Int,
        val body: ByteArray?,
    )

    // ATAK's client for [target], with the user's certificate for its connect string; null when it cannot make one.
    private fun client(target: BoundServer.Target): TakHttpClient? =
        try {
            TakHttpClient(HTTPS + target.host, target.connectString)
        } catch (_: RuntimeException) {
            null
        }

    // Past [ms], the request is aborted from the alarm thread, and what it was doing throws an IOException.
    private fun send(
        client: TakHttpClient,
        request: HttpRequestBase,
        cap: Int,
        ms: Long = SHORT_MS,
    ): Reply {
        request.params.setBooleanParameter(REDIRECTS, false)
        val deadline = abortAfter(request, ms)
        try {
            val response = client.execute(request)
            try {
                if (response.entity == null) return Reply(response.statusCode, null)
                val body = response.body?.let { Capped.read(it, cap) }
                if (body == null) request.abort() // close() would read the rest of the answer first
                return Reply(if (body == null) OVER_CAP else response.statusCode, body)
            } finally {
                response.close()
            }
        } finally {
            deadline.cancel(false)
        }
    }

    // Apart from [send], so the alarm's class names no TakHttpClient: the scan exception is for this class alone.
    private fun abortAfter(
        request: HttpRequestBase,
        ms: Long,
    ) = work.deadline(ms, request::abort)

    private companion object {
        const val HTTPS = "https://"
        const val REDIRECTS = "http.protocol.handle-redirects"
        const val OVER_CAP = -1
        const val SHORT_MS = 30_000L // a JSON answer: ATAK's 10 s connect and 15 s read, and a little more
        const val LONG_MS = 120_000L // the download and the upload, on a slow link
        const val UTF_8 = "UTF-8"
        const val OCTET = "application/octet-stream"
        const val JSON = "application/json"
        const val OK = 200

        // After the client's https://<host>:<ATAK's API port>/Marti.
        const val IS_ADMIN = "/api/util/isAdmin"
        const val TOOL_PROFILE = "/api/device/profile/tool/${OwnProfile.TOOL}"
        const val PROFILE = "/api/device/profile/${OwnProfile.NAME}"
        const val CREATE = "$PROFILE?group=${OwnProfile.GROUP}"
        const val UPLOAD = "$PROFILE/file?filename=${OwnProfile.FILE}"
        const val FILES = "$PROFILE/files"
        const val FILE = "$PROFILE/file"

        // The feed reads: only these, by guid, never by name.
        const val READABLE_FEEDS = "/api/missions?passwordProtected=false&defaultRole=true&tool=public"
        const val FEED = "/api/missions/guid/"
        const val CHANGES = "/changes?squashed=false&secago="
        const val SUBSCRIBERS = "/subscriptions"

        // The kinds of AUDIT line the feed reads count.
        const val REFUSED = "refused"
        const val FOREIGN = "foreign"
    }
}
