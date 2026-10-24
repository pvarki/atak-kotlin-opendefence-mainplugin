package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.PluginLog

/** TAK's [status] for one call, and the [value] read from a 200's body, null when it did not read as expected. */
class ProfileReply<T>(
    val status: Int,
    val value: T? = null,
)

/**
 * TAK's profile API as a setup publish calls it: fixed operations on ODMain's own profile, each on a constant path of
 * the one connection [C] a publish opens to the bound server. Each gives TAK's status, or null when no answer came.
 */
interface ProfileApi<C> {
    /** `GET /api/util/isAdmin`; [AdminAnswer.UNKNOWN] without an answer. */
    fun isAdmin(client: C): AdminAnswer

    /** `GET /api/device/profile/odmain-setup`: the profile TAK has by ODMain's name. */
    fun profile(client: C): ProfileReply<ProfileFacts>?

    /** `POST /api/device/profile/odmain-setup?group=default`. */
    fun create(client: C): Int?

    /** `PUT /api/device/profile/odmain-setup` with [OwnProfile.putBody] of [id]. */
    fun repair(
        client: C,
        id: Long,
    ): Int?

    /** `PUT /api/device/profile/odmain-setup/file?filename=odmain-setup.txt`: the new file's id. */
    fun upload(
        client: C,
        setup: ByteArray,
    ): ProfileReply<Long>?

    /** `GET /api/device/profile/odmain-setup/files`. */
    fun files(client: C): ProfileReply<List<ProfileFile>>?

    /** `DELETE /api/device/profile/odmain-setup/file/{id}`. */
    fun delete(
        client: C,
        id: Long,
    ): Int?

    /** `GET /api/device/profile/tool/odmain-setup`: the download any phone gets, a zip. */
    fun download(client: C): ProfileReply<ByteArray>?
}

/** How a publish went: its [outcome], and the server's download read back after a write. */
class Publication(
    val outcome: Published,
    val readBack: ByteArray? = null,
) {
    /** Whether the setup is on the server: phones may take it. */
    val written: Boolean get() = outcome == Published.LIVE || outcome == Published.LIVE_CLEANUP_PENDING
}

/**
 * One publish of a setup to ODMain's own profile, over [api] on [client], in this order: a fresh isAdmin; ODMain's
 * profile by name, created the first time, repaired once if a field is off, and checked before any write; the upload;
 * ODMain's own older copies deleted, by ids from the profile's own files list; and the download read back. A refusal
 * or no answer before the upload ends it with nothing written; after it, nothing fails the publish. Each write is
 * audited with its step, the ids and TAK's status, never the setup.
 */
class SetupPublish<C>(
    private val api: ProfileApi<C>,
    private val client: C,
    private val log: PluginLog,
) {
    fun run(setup: ByteArray): Publication =
        try {
            write(setup)
        } catch (stop: Stop) {
            Publication(stop.outcome)
        }

    private fun write(setup: ByteArray): Publication {
        when (api.isAdmin(client)) {
            AdminAnswer.ADMIN -> Unit
            AdminAnswer.NOT_ADMIN -> return Publication(Published.NOT_ADMIN)
            AdminAnswer.UNKNOWN -> return Publication(Published.FAILED)
        }
        val profile = ownProfile()
        val added = answered(api.upload(client, setup))
        log.audit("setup publish: upload to profile $profile answered ${added.status}")
        if (added.status != OK) stop(added.status)
        // Written: phones may take it from now on, so nothing below fails the publish.
        val newId = added.value
        val cleaned = newId != null && deleteOlder(profile, newId)
        val readBack = api.download(client)?.takeIf { it.status == OK }?.value
        return Publication(if (cleaned) Published.LIVE else Published.LIVE_CLEANUP_PENDING, readBack)
    }

    // ODMain's own profile's id, read by name: created the first time, repaired once if a field is off, and checked.
    private fun ownProfile(): Long {
        var reply = answered(api.profile(client))
        if (reply.status == NOT_FOUND) {
            val created = answered(api.create(client))
            log.audit("setup publish: create profile answered $created")
            if (created != OK && created != CREATED) stop(created)
            reply = answered(api.profile(client))
            if (reply.status == NOT_FOUND) throw Stop(Published.NOT_CREATED)
        }
        val found = facts(reply)
        when (OwnProfile.check(found)) {
            ProfileFit.OURS -> return found.id
            ProfileFit.FOREIGN -> throw Stop(Published.NOT_OURS)
            ProfileFit.REPAIR -> Unit
        }
        val repaired = answered(api.repair(client, found.id))
        log.audit("setup publish: repair profile ${found.id} answered $repaired")
        val after = facts(answered(api.profile(client)))
        val fit = OwnProfile.check(after)
        if (repaired != OK) log.audit("setup publish: profile ${after.id} after the failed repair: $fit")
        if (repaired != OK) stop(repaired)
        if (fit != ProfileFit.OURS || after.id != found.id) throw Stop(Published.NOT_OURS)
        return after.id
    }

    // Deletes ODMain's own copies older than [newId], by ids from the profile's own files list; whether all went. No
    // answer ends the cleanup.
    private fun deleteOlder(
        profile: Long,
        newId: Long,
    ): Boolean {
        val listed = api.files(client) ?: return false
        val files = listed.value?.takeIf { listed.status == OK } ?: return false
        var all = true
        for (id in OwnProfile.staleFileIds(files, newId)) {
            val deleted = api.delete(client, id) ?: return false
            log.audit("setup publish: delete file $id of profile $profile answered $deleted")
            all = all && deleted == OK
        }
        return all
    }

    private fun facts(reply: ProfileReply<ProfileFacts>): ProfileFacts {
        if (reply.status != OK) stop(reply.status)
        return reply.value ?: throw Stop(Published.FAILED)
    }

    // No answer before the upload: nothing was written that phones take, so it is safe to try again.
    private fun <T : Any> answered(reply: T?): T = reply ?: throw Stop(Published.FAILED)

    // A refusal ends the publish: 401 or 403 means TAK does not take this user for an admin; anything else, try again.
    private fun stop(status: Int): Nothing =
        throw Stop(if (status == UNAUTHORIZED || status == FORBIDDEN) Published.NOT_ADMIN else Published.FAILED)

    private class Stop(
        val outcome: Published,
    ) : Exception()

    private companion object {
        const val OK = 200
        const val CREATED = 201
        const val UNAUTHORIZED = 401
        const val FORBIDDEN = 403
        const val NOT_FOUND = 404
    }
}
