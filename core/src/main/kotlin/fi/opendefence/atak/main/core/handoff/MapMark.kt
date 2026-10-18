package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.item.splitStamp
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.titleCount
import fi.opendefence.atak.main.core.symbol.withoutCount

/**
 * A map item as ATAK holds it, read raw by `:app`: what decides whether ODMain offers to hand it on, and what its
 * [Snapshot] is made of. Nothing here is trusted: a received mark's values come from the network.
 */
data class MapMark(
    val uid: String,
    /** The CoT type. */
    val type: String,
    /** ATAK's `milsym`: the `<__milicon>` code, in whatever form the sender used. */
    val sidc: String? = null,
    /** Its title on the map. */
    val title: String? = null,
    val lat: Double,
    val lon: Double,
    /** Height above the ellipsoid, metres, when ATAK has one. */
    val hae: Double? = null,
    /** Circular error, metres, when ATAK has one. */
    val ce: Double? = null,
    /** When it was last updated, epoch milliseconds. */
    val time: Long,
    /** A point marker, not a line, an area or a route. */
    val point: Boolean,
    /** This device's own marker or a TAK contact: never handed on. */
    val contact: Boolean = false,
    /** Its `__odmain` detail as ODMain keeps it on the item, without the `odmain.` prefix. */
    val detail: Map<String, String> = emptyMap(),
)

/**
 * The mark's identity when ODMain may offer to hand it on: a point with a valid uid that is neither this device nor a
 * contact, and whose type and code agree on who it is. Otherwise null.
 */
fun MapMark.handoffIdentity(): Identity? = identity()?.takeIf { isUid(uid) }

/** Whether a live offer would take [mark] but for its uid, which fails the CoT uid grammar: a refusal to count. */
fun HandoffRegistry.refusesUid(
    mark: MapMark,
    role: String?,
): Boolean {
    val identity = mark.identity() ?: return false
    return !isUid(mark.uid) && offersFor(identity, role, null).isNotEmpty()
}

private fun MapMark.identity(): Identity? = if (!point || contact) null else Identity.fromCotType(type, sidc)

/**
 * Whether the live offer [id] would turn [mark] away for the mark's sake: it is no longer one ODMain hands on, or of
 * an identity the offer no longer takes. False when the offer is gone, or takes the mark but not this device's role.
 */
fun HandoffRegistry.noLongerTakes(
    mark: MapMark,
    id: String,
): Boolean {
    val held = offers.firstOrNull { it.id == id } ?: return false
    return mark.handoffIdentity()?.let { it !in held.accepts } ?: true
}

/** The offers for [mark], in the chooser's order; none for a mark ODMain never hands on. */
fun HandoffRegistry.offersFor(
    mark: MapMark,
    role: String?,
    lastUsed: String?,
): List<Offer> = mark.handoffIdentity()?.let { offersFor(it, role, lastUsed) }.orEmpty()

/**
 * The mark as the user saw it, to hand on, or null when its uid, type, position or time fail the contract. An optional
 * value that fails is left out, and a title too long for a label goes without its placing stamp. It is this device's
 * [own] only when this device placed it, as its own marks record: its owner and parent are the sender's word.
 */
fun MapMark.snapshot(own: Boolean): Snapshot? {
    val observation = OdmainDetail.decodeObservation(detail)
    val owner = observation?.owner
    val count = observation?.count
    val rest = title?.let { splitStamp(it).second }
    // An air mark's count before its name, `3× `, may make it too long: the count travels on its own.
    val bare = rest?.takeIf { count != null && titleCount(it) == count }?.let(::withoutCount)
    val name = title?.takeIf(ConfigText::isLabel) ?: rest?.takeIf(ConfigText::isLabel) ?: bare?.takeIf(ConfigText::isLabel)
    return try {
        Snapshot(
            uid = uid,
            type = type,
            sidc = sidc?.takeIf { Snapshot.isCode(it) },
            name = name,
            lat = lat,
            lon = lon,
            hae = hae?.takeIf { Snapshot.isHeight(it) },
            ce = ce?.takeIf { Snapshot.isError(it) },
            time = time,
            own = own,
            owner = owner,
            unit = observation?.unit,
            count = count,
            activity = observation?.activity,
        )
    } catch (e: IllegalArgumentException) {
        null
    }
}
