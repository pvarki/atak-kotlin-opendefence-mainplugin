package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.PluginLog
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SetupPublishTest {
    private val setup = "odmain-setup|1\n".toByteArray()
    private val audits = mutableListOf<String>()
    private val handler =
        object : Handler() {
            override fun publish(record: LogRecord) {
                if (record.level == PluginLog.AUDIT) audits += record.message
            }

            override fun flush() = Unit

            override fun close() = Unit
        }

    // A strong reference for the whole test: JUL holds loggers weakly.
    private val logger =
        Logger.getLogger(TAG).apply {
            useParentHandlers = false
            addHandler(handler)
        }

    @AfterTest
    fun detach() = logger.removeHandler(handler)

    private fun publish(tak: FakeTak): Publication = SetupPublish(tak, Unit, PluginLog(TAG)).run(setup)

    @Test
    fun `writes to ODMain's own profile, deletes its older copies and reads the download back`() {
        val tak = FakeTak(ours(5), ProfileFile(3, FILE), ProfileFile(4, "other.txt"), ProfileFile(7, FILE))
        val done = publish(tak)
        assertEquals(Published.LIVE, done.outcome)
        assertTrue(done.written)
        assertContentEquals(setup, done.readBack)
        assertEquals(listOf("isAdmin", "profile", "upload", "files", "delete 3", "delete 7", "download"), tak.calls)
        assertEquals(listOf(ProfileFile(4, "other.txt"), ProfileFile(10, FILE)), tak.files)
        assertEquals(
            listOf(
                "setup publish: upload to profile 5 answered 200",
                "setup publish: delete file 3 of profile 5 answered 200",
                "setup publish: delete file 7 of profile 5 answered 200",
            ),
            audits,
        )
    }

    @Test
    fun `asks TAK isAdmin before anything else, and without a yes writes nothing`() {
        mapOf(AdminAnswer.NOT_ADMIN to Published.NOT_ADMIN, AdminAnswer.UNKNOWN to Published.FAILED).forEach { (answer, outcome) ->
            val tak = FakeTak(ours(5)).apply { admin = answer }
            assertEquals(outcome, publish(tak).outcome)
            assertEquals(listOf("isAdmin"), tak.calls)
        }
        assertEquals(emptyList(), audits)
    }

    @Test
    fun `the first publish creates ODMain's profile, repairs it once and checks it again`() {
        val tak = FakeTak(null)
        assertEquals(Published.LIVE, publish(tak).outcome)
        assertEquals(listOf("isAdmin", "profile", "create", "profile", "repair", "profile", "upload", "files", "download"), tak.calls)
        assertEquals(ours(42), tak.profile)
        assertEquals(
            listOf(
                "setup publish: create profile answered 201",
                "setup publish: repair profile 42 answered 200",
                "setup publish: upload to profile 42 answered 200",
            ),
            audits,
        )
        assertEquals(Published.LIVE, publish(FakeTak(null).apply { created = OK }).outcome, "TAK may answer a create with 200")
    }

    @Test
    fun `a create TAK refuses, does not keep or does not answer writes nothing`() {
        val cases =
            listOf(
                FakeTak(null).apply { answers["create"] = 403 } to Published.NOT_ADMIN,
                FakeTak(null).apply { answers["create"] = 500 } to Published.FAILED,
                FakeTak(null).apply { answers["create"] = null } to Published.FAILED,
                FakeTak(null).apply { creates = { null } } to Published.NOT_CREATED,
                FakeTak(null).apply { answers["profile#2"] = 500 } to Published.FAILED,
            )
        cases.forEach { (tak, outcome) ->
            assertEquals(outcome, publish(tak).outcome, "${tak.answers}")
            assertTrue(tak.writes().isEmpty(), "${tak.calls}")
        }
    }

    @Test
    fun `a profile of ODMain's name that is not ODMain's is never written to`() {
        listOf(
            ours(5).copy(name = "Default-ATAK"),
            ours(5).copy(name = "odmain-setup "),
            ours(5).copy(name = null),
            ours(0),
            ours(-1),
            ours(0).copy(active = false),
        ).forEach {
            val tak = FakeTak(it)
            assertEquals(Published.NOT_OURS, publish(tak).outcome, "$it")
            assertEquals(listOf("isAdmin", "profile"), tak.calls)
        }
        assertEquals(emptyList(), audits)
    }

    @Test
    fun `a repair that moves the profile to another id or leaves a field off uploads nothing`() {
        listOf<(ProfileFacts) -> ProfileFacts>({ ours(it.id + 1) }, { it }, { ours(it.id).copy(name = "other") }).forEach { repair ->
            val tak = FakeTak(ours(5).copy(tool = null)).apply { repairs = repair }
            assertEquals(Published.NOT_OURS, publish(tak).outcome)
            assertEquals(listOf("isAdmin", "profile", "repair", "profile"), tak.calls)
        }
    }

    @Test
    fun `a repair TAK refuses ends the publish, audited with the profile as it then is`() {
        mapOf(403 to Published.NOT_ADMIN, 401 to Published.NOT_ADMIN, 500 to Published.FAILED).forEach { (status, outcome) ->
            audits.clear()
            val tak = FakeTak(ours(5).copy(active = false)).apply { answers["repair"] = status }
            assertEquals(outcome, publish(tak).outcome)
            assertEquals(listOf("isAdmin", "profile", "repair", "profile"), tak.calls)
            assertEquals(
                listOf(
                    "setup publish: repair profile 5 answered $status",
                    "setup publish: profile 5 after the failed repair: REPAIR",
                ),
                audits,
            )
        }
    }

    @Test
    fun `an upload TAK refuses deletes nothing`() {
        mapOf(403 to Published.NOT_ADMIN, 500 to Published.FAILED, -1 to Published.FAILED).forEach { (status, outcome) ->
            audits.clear()
            val tak = FakeTak(ours(5), ProfileFile(3, FILE)).apply { answers["upload"] = status }
            val done = publish(tak)
            assertEquals(outcome, done.outcome)
            assertNull(done.readBack)
            assertEquals(listOf("isAdmin", "profile", "upload"), tak.calls)
            assertEquals(listOf(ProfileFile(3, FILE)), tak.files)
            assertEquals(listOf("setup publish: upload to profile 5 answered $status"), audits)
        }
    }

    @Test
    fun `no answer before the upload ends the publish with nothing written`() {
        listOf("profile", "profile#2", "profile#3", "repair", "upload").forEach { call ->
            val tak = FakeTak(null).apply { answers[call] = null }
            val done = publish(tak)
            assertEquals(Published.FAILED, done.outcome, call)
            assertTrue(!done.written && tak.files.isEmpty(), call)
        }
    }

    @Test
    fun `a profile read TAK refuses or that does not read ends the publish`() {
        val cases =
            listOf(
                FakeTak(ours(5)).apply { answers["profile"] = 401 } to Published.NOT_ADMIN,
                FakeTak(ours(5)).apply { answers["profile"] = 500 } to Published.FAILED,
                FakeTak(ours(5)).apply { answers["profile"] = -1 } to Published.FAILED,
                FakeTak(ours(5)).apply { unreadable += "profile" } to Published.FAILED,
                FakeTak(ours(5).copy(active = false)).apply { answers["profile#2"] = 403 } to Published.NOT_ADMIN,
            )
        cases.forEach { (tak, outcome) ->
            assertEquals(outcome, publish(tak).outcome, "${tak.answers}")
            assertTrue("upload" !in tak.calls, "${tak.calls}")
        }
    }

    @Test
    fun `without the new file's id, or a files list that reads, nothing is deleted`() {
        val cases =
            listOf(
                FakeTak(ours(5), ProfileFile(3, FILE)).apply { unreadable += "upload" },
                FakeTak(ours(5), ProfileFile(3, FILE)).apply { unreadable += "files" },
                FakeTak(ours(5), ProfileFile(3, FILE)).apply { answers["files"] = 500 },
                FakeTak(ours(5), ProfileFile(3, FILE)).apply { answers["files"] = null },
            )
        cases.forEach { tak ->
            val done = publish(tak)
            assertEquals(Published.LIVE_CLEANUP_PENDING, done.outcome)
            assertContentEquals(setup, done.readBack)
            assertTrue(tak.calls.none { it.startsWith("delete") }, "${tak.calls}")
            assertTrue(ProfileFile(3, FILE) in tak.files)
        }
        assertEquals(listOf("isAdmin", "profile", "upload", "download"), cases[0].calls)
    }

    @Test
    fun `a delete that fails leaves the cleanup to the next publish, and no answer stops it`() {
        val refused = FakeTak(ours(5), ProfileFile(3, FILE), ProfileFile(7, FILE)).apply { answers["delete 3"] = 500 }
        assertEquals(Published.LIVE_CLEANUP_PENDING, publish(refused).outcome)
        assertEquals(listOf(ProfileFile(3, FILE), ProfileFile(10, FILE)), refused.files)
        assertTrue("setup publish: delete file 3 of profile 5 answered 500" in audits)

        val silent = FakeTak(ours(5), ProfileFile(3, FILE), ProfileFile(7, FILE)).apply { answers["delete 3"] = null }
        assertEquals(Published.LIVE_CLEANUP_PENDING, publish(silent).outcome)
        assertEquals(listOf("isAdmin", "profile", "upload", "files", "delete 3", "download"), silent.calls)
    }

    @Test
    fun `the read-back is the download a phone gets, or none, and never fails a write`() {
        listOf<Int?>(500, null).forEach { status ->
            val tak = FakeTak(ours(5)).apply { answers["download"] = status }
            val done = publish(tak)
            assertEquals(Published.LIVE, done.outcome)
            assertNull(done.readBack)
        }
    }

    @Test
    fun `only a live outcome counts as written`() {
        Published.entries.forEach {
            assertEquals(it == Published.LIVE || it == Published.LIVE_CLEANUP_PENDING, Publication(it).written, "$it")
        }
    }

    /**
     * TAK's profile API in memory, as each test sets it up: ODMain's [profile], null before it exists, and its [files].
     * [answers] makes a call answer a status instead, or nothing (null), and leaves the server as it was: by its turn,
     * `profile#2`, or every time, `profile`. A call in [unreadable] answers 200 with a body that does not read.
     */
    private class FakeTak(
        var profile: ProfileFacts?,
        vararg files: ProfileFile,
    ) : ProfileApi<Unit> {
        val calls = mutableListOf<String>()
        val files = files.toMutableList()
        val answers = mutableMapOf<String, Int?>()
        val unreadable = mutableSetOf<String>()
        var admin = AdminAnswer.ADMIN

        // What a create leaves, a field off as TAK makes it, and what a repair leaves.
        var creates: () -> ProfileFacts? = { ProfileFacts(42, OwnProfile.NAME, true, null, null, listOf(OwnProfile.GROUP)) }
        var repairs: (ProfileFacts) -> ProfileFacts = { ours(it.id) }
        var created = CREATED
        private var nextFile = 10L
        private var newest: ByteArray? = null

        fun writes() = calls.filter { it in listOf("repair", "upload") || it.startsWith("delete") }

        override fun isAdmin(client: Unit): AdminAnswer {
            calls += "isAdmin"
            return admin
        }

        override fun profile(client: Unit) = answer("profile") { profile?.let { ProfileReply(OK, it) } ?: ProfileReply(NOT_FOUND) }

        override fun create(client: Unit) = status("create", created) { profile = creates() }

        override fun repair(
            client: Unit,
            id: Long,
        ) = status("repair", OK) { profile = profile?.takeIf { it.id == id }?.let(repairs) }

        override fun upload(
            client: Unit,
            setup: ByteArray,
        ) = answer("upload") {
            files += ProfileFile(nextFile, OwnProfile.FILE)
            newest = setup
            ProfileReply(OK, nextFile++)
        }

        override fun files(client: Unit) = answer("files") { ProfileReply(OK, files.toList()) }

        override fun delete(
            client: Unit,
            id: Long,
        ) = status("delete $id", OK) { files.removeAll { it.id == id } }

        override fun download(client: Unit) = answer("download") { ProfileReply(OK, newest) }

        private fun <T> answer(
            call: String,
            real: () -> ProfileReply<T>,
        ): ProfileReply<T>? {
            calls += call
            val scripted = listOf("$call#${calls.count { it == call }}", call).firstOrNull { it in answers }
            if (scripted != null) return answers[scripted]?.let { ProfileReply(it) }
            val reply = real()
            return if (call in unreadable) ProfileReply(reply.status) else reply
        }

        private fun status(
            call: String,
            status: Int,
            real: () -> Unit,
        ): Int? =
            answer(call) {
                real()
                ProfileReply<Unit>(status)
            }?.status
    }

    private companion object {
        const val TAG = "setup-publish-test"
        const val FILE = OwnProfile.FILE
        const val OK = 200
        const val CREATED = 201
        const val NOT_FOUND = 404

        fun ours(id: Long) = ProfileFacts(id, OwnProfile.NAME, true, OwnProfile.TYPE, OwnProfile.TOOL, listOf(OwnProfile.GROUP))
    }
}
