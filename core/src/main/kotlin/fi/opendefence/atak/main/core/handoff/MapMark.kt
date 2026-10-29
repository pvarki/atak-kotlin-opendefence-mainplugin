package fi.opendefence.atak.main.core.handoff

import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.item.splitStamp
import fi.opendefence.atak.main.core.send.FireRequest
import fi.opendefence.atak.main.core.send.FireTarget
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.titleCount
import fi.opendefence.atak.main.core.symbol.withoutCount

/**
 * A map item as ATAK holds it, read raw by `:app`: what decides whether ODMain shows Send to… on it or offers to hand
 * it on, and what its [Snapshot] is made of. Nothing here is trusted: a received item's values come from the network.
 */
data class MapMark(
    val uid: String,
    /** The CoT type. */
    val type: String,
    /** ATAK's `how`, e.g. `h-g-i-g-o`, or null when it has none; one starting `m-` is a machine's. */
    val how: String?,
    /** ATAK's `milsym`: the `<__milicon>` code, in whatever form the sender used. */
    val sidc: String? = null,
    /** Its title on the map. */
    val title: String? = null,
    /** With [lon], a point's spot, or the centre of the bounds of a line, an area or a route. */
    val lat: Double,
    val lon: Double,
    /** Height above the ellipsoid, metres, when ATAK has one. */
    val hae: Double? = null,
    /** Circular error, metres, when ATAK has one. */
    val ce: Double? = null,
    /** When it was observed, epoch milliseconds, never later than when ATAK took it in; an edit keeps it. */
    val time: Long,
    /** A point marker, not a line, an area or a route. */
    val point: Boolean,
    /** A drawing ATAK holds as closed: an area. Only a freeform shape (`u-d-f`) needs it. */
    val closed: Boolean = false,
    /** This device's own marker or a TAK contact: never handed on. */
    val contact: Boolean = false,
    /** Its `__odmain` detail as ODMain keeps it on the item, without the `odmain.` prefix. */
    val detail: Map<String, String> = emptyMap(),
)

/**
 * Whether Send to… shows on the item: a point (`a-…`, `b-m-p-…`), a drawing (`u-d-…`), a range and bearing line
 * (`u-rb-a`) or a route (`b-m-r`) with a valid uid, but never this device's own marker, a TAK contact or a machine's
 * track (an `a-…` whose `how` starts `m-`), so a machine's track, the user's own marker and other users' positions
 * never go out as reports.
 */
fun MapMark.sendable(): Boolean = isUid(uid) && sendableKind()

// The rule without the uid check: refusesUid counts a bad uid separately.
private fun MapMark.sendableKind(): Boolean =
    !contact && (type == "b-m-r" || KINDS.any(type::startsWith)) && !(type.startsWith("a-") && how?.startsWith("m-") == true)

// Points (2525 marks and ATAK's own points), drawings and range and bearing lines; a route is `b-m-r` exactly.
private val KINDS = listOf("a-", "b-m-p-", "u-d-", "u-rb-a")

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
    if (isUid(mark.uid)) return false
    val identity = mark.identity()
    return (identity != null && offersFor(identity, role, null).isNotEmpty()) ||
        (destinations(role) + fires(role)).any { it.takes(mark) }
}

private fun MapMark.identity(): Identity? = if (!point || contact) null else Identity.fromCotType(type, sidc)

/**
 * What a request for fires may be about, as `contract/IN-ATAK.md` gives it (Fires, Asking): a hostile or unknown point
 * mark, or a drawn area; null for any other item, and for one whose uid fails the CoT uid grammar.
 */
fun MapMark.fireTarget(): FireTarget? = if (isUid(uid)) fireKind() else null

// The rule without the uid check. A drawing's identity is its code's, as ODMain reads it; a mark's is its type's.
private fun MapMark.fireKind(): FireTarget? =
    FireRequest.target(type, how, point, closed, if (point) null else Identity.fromCotType(type, sidc), contact)

// Whether the offer takes [mark], its uid and this device's role aside: a Request fires offer only what a request may be
// about, a mark whose identity it takes and an area only with `areas`; a Send to… offer only an item Send to… shows,
// and with `any` every such item; an offer otherwise only a point of an identity it takes.
private fun Offer.takes(mark: MapMark): Boolean =
    if (fires) {
        when (mark.fireKind()) {
            FireTarget.MARK -> mark.identity()?.let { it in accepts } == true
            FireTarget.AREA -> areas
            null -> false
        }
    } else {
        (!send || mark.sendableKind()) && (anyItem || mark.identity()?.let { it in accepts } == true)
    }

/**
 * Whether the live offer [id] turns [mark] away because of the mark: a bad uid, an item Send to… does not show (for a
 * Send to… offer), what a request cannot be about (for a Request fires offer), or an identity the offer does not take. False when the offer is gone, or takes the mark but not
 * this device's role.
 */
fun HandoffRegistry.noLongerTakes(
    mark: MapMark,
    id: String,
): Boolean {
    val held = offers.firstOrNull { it.id == id } ?: return false
    return !isUid(mark.uid) || !held.takes(mark)
}

/** The Send to… rows for [mark] on a device in ATAK [role], in arrival order; none for an item without Send to…. */
fun HandoffRegistry.destinationsFor(
    mark: MapMark,
    role: String?,
): List<Offer> = if (isUid(mark.uid)) destinations(role).filter { it.takes(mark) } else emptyList()

/**
 * The Request fires rows for [mark] on a device in ATAK [role], in arrival order, the order Send to… lists its rows: the
 * live `where=fires` offers that take it, for a mark those whose `ids` take its identity, for an area those with
 * `areas=1`. None for an item a request cannot be about.
 */
fun HandoffRegistry.firesRows(
    mark: MapMark,
    role: String?,
): List<Offer> = if (isUid(mark.uid)) fires(role).filter { it.takes(mark) } else emptyList()

/**
 * The live offer [id], a HAND TO entry, a Send to… row or a Request fires row, when it takes [mark] on a device in ATAK
 * [role]: what a tap hands the item to, checked again at the tap. Null when it went or no longer takes the item.
 */
fun HandoffRegistry.offerFor(
    mark: MapMark,
    role: String?,
    id: String,
): Offer? = (offersFor(mark, role, null) + destinationsFor(mark, role) + firesRows(mark, role)).firstOrNull { it.id == id }

/** The HAND TO offers for [mark], in the chooser's order; none for a mark ODMain never hands on. */
fun HandoffRegistry.offersFor(
    mark: MapMark,
    role: String?,
    lastUsed: String?,
): List<Offer> = mark.handoffIdentity()?.let { offersFor(it, role, lastUsed) }.orEmpty()

/**
 * The mark as the user saw it, to hand on, or null when its uid, type, position or time fail [Snapshot]'s checks, as
 * `contract/IN-ATAK.md` gives them. An optional value that fails is left out, a code, a height and an error are a
 * point's only, and a title too long for a name goes without its placing stamp. It is this device's [own] only when
 * this device placed it, as its own marks record: its owner and parent are the sender's word.
 */
fun MapMark.snapshot(own: Boolean): Snapshot? {
    val observation = OdmainDetail.decodeObservation(detail)
    val owner = observation?.owner?.takeIf(Snapshot::isText)
    val count = observation?.count
    val rest = title?.let { splitStamp(it).second }
    // An air mark's count before its name, `3× `, may make it too long: the count travels on its own.
    val bare = rest?.takeIf { count != null && titleCount(it) == count }?.let(::withoutCount)
    val name = title?.takeIf(Snapshot::isText) ?: rest?.takeIf(Snapshot::isText) ?: bare?.takeIf(Snapshot::isText)
    return try {
        Snapshot(
            uid = uid,
            type = type,
            sidc = sidc?.takeIf { point && Snapshot.isCode(it) },
            name = name,
            lat = lat,
            lon = lon,
            hae = hae?.takeIf { point && Snapshot.isHeight(it) },
            ce = ce?.takeIf { point && Snapshot.isError(it) },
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
