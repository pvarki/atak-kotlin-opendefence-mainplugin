package fi.opendefence.atak.main.api

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.atakmap.android.ipc.AtakBroadcast
import com.atakmap.android.maps.MapView
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.handoff.BarApi
import fi.opendefence.atak.main.core.handoff.BarRegistry
import fi.opendefence.atak.main.core.handoff.Call
import fi.opendefence.atak.main.core.handoff.CallState
import fi.opendefence.atak.main.core.handoff.FiresApi
import fi.opendefence.atak.main.core.handoff.HandoffApi
import fi.opendefence.atak.main.core.handoff.HandoffRegistry
import fi.opendefence.atak.main.core.handoff.MarkOpenApi
import fi.opendefence.atak.main.core.handoff.MarkOpenResult
import fi.opendefence.atak.main.core.handoff.SettingsApi
import fi.opendefence.atak.main.core.handoff.UnitApi
import fi.opendefence.atak.main.core.handoff.UnitRate
import fi.opendefence.atak.main.core.handoff.Verdict
import fi.opendefence.atak.main.core.inbox.InboxPost
import fi.opendefence.atak.main.core.inbox.Post
import fi.opendefence.atak.main.core.inbox.PostClear
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.marker.MarkerTool
import fi.opendefence.atak.main.send.FireSheet
import java.util.UUID

/**
 * ODMain's end of the family API (`contract/IN-ATAK.md`) on AtakBroadcast, ATAK's in-process bus, never a system
 * broadcast. Of each message it copies only the extras [HandoffApi] or [BarApi] lists, with getStringExtra, for `:core`
 * to decode: it never reads a Parcelable or Serializable extra and never walks the Bundle. Each message is handled on
 * its own, and one that fails is dropped whole: counted as unreadable when its extras could not be read, else as a
 * message ODMain failed to handle. Every refusal is counted for the AUDIT log, by kind, never with content; a bar
 * button the bar lacks is also named by its provider, as [BarRegistry.missing] says. Any app on the device can put a
 * message on this bus, so an OFFER, WITHDRAW or thumb bar message without this start's nonce, or a result without its
 * call's key, counts as forged. A bar offer held for its icon's picture is looked at again when
 * [BarRegistry.nextLook] says, sending nothing. Questions about units are answered from [units], at
 * most 50 a second in all. The fires plugins' messages, with the same nonce, go to [fires], and those of the settings
 * they offer for the whole operation to [settings]. A fires plugin's open, with the same nonce, opens the Request sheet
 * ([fireSheet]) on the broadcast's thread, the map's, as a unit pick opens its picker. A plugin's mark open, with the same
 * nonce, opens the marker popup at its point ([tool]), and ODMain tells every plugin how it ended, never with a position.
 * A post or clear for the Inbox from a source in `:core`'s table, with the same nonce, goes to [events]; one without it is
 * counted as forged before anything else, and ODMain sends READY once at start.
 */
internal class ApiBridge(
    private val registry: HandoffRegistry,
    /** The family plugins' thumb bar buttons, with the same nonce as [registry]. */
    private val bar: BarRegistry,
    /** ODMain's answers about its ORBAT, and its unit picker. */
    private val units: Units,
    /** The fires plugins and the requests they take, with the same nonce as [registry]. */
    private val fires: Fires,
    /** The Request sheet, which a fires plugin asks to open. */
    private val fireSheet: FireSheet,
    /** The marker popup, which a family plugin asks to open at a point. */
    private val tool: MarkerTool,
    /** The settings the family plugins offer, with the same nonce as [registry]. */
    private val settings: OfferedSettings,
    /** This start's nonce, the one [registry] and [bar] hold: a UNIT_PICK must echo it. */
    private val nonce: String,
    /** ODMain's own version, for PING. */
    version: String,
    private val refusals: Refusals,
    private val events: Events,
    private val log: PluginLog,
) {
    /** What the bridge tells the rest of ODMain, on the thread ATAK delivers broadcasts on. */
    interface Events {
        /** A provider reported [state] on a [call] ODMain issued; each state once. */
        fun result(
            call: Call,
            state: CallState,
        )

        /** The thumb bar's family plugin buttons came, went, or changed their badges. */
        fun barChanged()

        /** A source in ODMain's table posted [post], with this start's nonce. */
        fun posted(post: Post)

        /** A source in ODMain's table cleared a post [clear], with this start's nonce. */
        fun cleared(clear: PostClear)
    }

    private val ver = version.takeIf(HandoffApi::isVer)
    private val unitRate = UnitRate()
    private var overRateAt = -1L
    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                val message = intent ?: return
                val buttons = bar.buttons
                try {
                    handle(message)
                } catch (_: UnreadableExtras) {
                    dropped("unreadable messages") // extras that cannot be read: the sender's
                } catch (_: RuntimeException) {
                    dropped("messages ODMain failed to handle") // a message read cleanly: ODMain's own, no sender to blame
                }
                if (bar.buttons != buttons) events.barChanged()
                lookLater()
            }
        }

    private val looker =
        object : Runnable {
            override fun run() {
                val buttons = bar.buttons
                repeat(bar.look()) { refused(Verdict.UNKNOWN, "bar offers") }
                if (bar.buttons != buttons) {
                    log.info("a held bar offer is on the bar now")
                    events.barChanged()
                }
                lookLater()
            }
        }

    fun start() {
        val filter =
            AtakBroadcast.DocumentedIntentFilter().apply {
                addAction(HandoffApi.OFFER, "A family plugin offers to act on marks")
                addAction(HandoffApi.WITHDRAW, "A family plugin takes back its offers")
                addAction(HandoffApi.RESULT, "A family plugin reports on a hand-off")
                addAction(HandoffApi.PING, "A plugin asks whether ODMain is here")
                addAction(BarApi.OFFER, "A family plugin offers a thumb bar button")
                addAction(BarApi.WITHDRAW, "A family plugin takes back its thumb bar buttons")
                addAction(BarApi.BADGE, "A family plugin sets its thumb bar button's count")
                addAction(FiresApi.OFFER, "A fires plugin offers to take fire requests")
                addAction(FiresApi.WITHDRAW, "A fires plugin takes no more fire requests")
                addAction(FiresApi.FORM_RESULT, "A fires plugin fills the Request sheet")
                addAction(FiresApi.STATUS, "A fires plugin says where a fire request stands")
                addAction(FiresApi.OPEN, "A fires plugin asks to open the Request sheet on a mark")
                addAction(MarkOpenApi.OPEN, "A family plugin asks to open the marker popup at a point")
                addAction(SettingsApi.OFFER, "A family plugin offers a setting for the whole operation")
                addAction(SettingsApi.WITHDRAW, "A family plugin takes back its settings")
                addAction(SettingsApi.PICK_RESULT, "A family plugin says which value an admin picked for a setting")
                addAction(UnitApi.UNIT, "A plugin asks about a unit of the ORBAT")
                addAction(UnitApi.PICK, "A family plugin asks the user to pick a unit")
                addAction(InboxPost.POST, "A family plugin puts a row in the Inbox")
                addAction(InboxPost.CLEAR, "A family plugin takes a row out of the Inbox")
            }
        AtakBroadcast.getInstance().registerReceiver(receiver, filter)
        discover(registry)
        broadcast(InboxPost.READY, InboxPost.ready())
    }

    /**
     * Stops taking messages and looking for the pictures of the bar offers held. The offers held go with this start's
     * [BarRegistry], which ODMain drops on stopping.
     */
    fun stop() {
        AtakBroadcast.getInstance().unregisterReceiver(receiver)
        MapView.getMapView()?.removeCallbacks(looker)
    }

    // The next look for the pictures of the bar offers held, if any, in place of one already due.
    private fun lookLater() {
        val map = MapView.getMapView() ?: return
        map.removeCallbacks(looker)
        bar.nextLook()?.let { map.postDelayed(looker, it) }
    }

    private fun handle(intent: Intent) {
        when (intent.action) {
            HandoffApi.OFFER -> {
                val (offer, nonce) = HandoffApi.decodeOffer(extras(intent, HandoffApi.OFFER_KEYS)) ?: return dropped("malformed offers")
                refused(registry.offer(offer, nonce), "offers")
            }

            HandoffApi.WITHDRAW -> {
                val (withdraw, nonce) =
                    HandoffApi.decodeWithdraw(extras(intent, HandoffApi.WITHDRAW_KEYS)) ?: return dropped("malformed withdrawals")
                if (registry.withdraw(withdraw, nonce) == Verdict.FORGED) dropped("forged withdrawals")
            }

            HandoffApi.RESULT -> {
                val result = HandoffApi.decodeResult(extras(intent, HandoffApi.RESULT_KEYS)) ?: return dropped("malformed results")
                val forged = registry.forged
                // A call ODMain never issued, one that has ended, or a repeated state; or forged, without the call's key.
                val call = registry.result(result) ?: return dropped(if (registry.forged > forged) "forged results" else "stray results")
                events.result(call, result.state)
            }

            HandoffApi.PING -> {
                val id = HandoffApi.decodePing(extras(intent, HandoffApi.PING_KEYS)) ?: return dropped("malformed pings")
                // With this start's nonce: a provider takes it only from the reply to its own PING.
                ver?.let { broadcast(HandoffApi.PING_RESULT, registry.pingResult(id, it)) }
            }

            UnitApi.UNIT -> {
                val ask = UnitApi.decodeUnit(extras(intent, UnitApi.UNIT_KEYS)) ?: return dropped("malformed unit questions")
                val now = SystemClock.elapsedRealtime()
                if (!unitRate.allow(now)) {
                    // Once a second, not once a message.
                    if (now / MS_PER_S != overRateAt) dropped("unit questions over the rate")
                    overRateAt = now / MS_PER_S
                    return
                }
                broadcast(UnitApi.UNIT_RESULT, units.answer(ask))
            }

            UnitApi.PICK -> {
                val (pick, echoed) = UnitApi.decodePick(extras(intent, UnitApi.PICK_KEYS)) ?: return dropped("malformed unit picks")
                if (echoed != nonce) return dropped("forged unit picks")
                units.pick(pick)
            }

            MarkOpenApi.OPEN -> {
                val read = extras(intent, MarkOpenApi.OPEN_KEYS)
                val (open, echoed) = MarkOpenApi.decodeOpen(read) ?: return dropped("malformed mark opens")
                if (echoed != nonce) return dropped("forged mark opens")
                if (MarkOpenApi.leftOut(read, open)) dropped("malformed heights or error radii of mark opens")
                // The plugin's height and error radius ride on the point: latitude, longitude, HAE, CE, LE. One not given is NaN.
                val at = GeoPoint(open.lat, open.lon, open.hae ?: Double.NaN, open.ce?.toDouble() ?: Double.NaN, Double.NaN)
                tool.openAt(at, open.line) { state, uid ->
                    // Once, when it ended: the state and a placed mark's uid, never the point.
                    broadcast(MarkOpenApi.RESULT, MarkOpenApi.encode(MarkOpenResult(open.call, state, uid?.takeIf(::isUid))))
                }
            }

            InboxPost.POST -> {
                val (post, echoed) = InboxPost.parse(extras(intent, InboxPost.KEYS)) ?: return dropped("malformed inbox posts")
                if (echoed != nonce) return dropped("forged inbox posts")
                events.posted(post)
            }

            InboxPost.CLEAR -> {
                val (clear, echoed) = InboxPost.parseClear(extras(intent, InboxPost.CLEAR_KEYS)) ?: return dropped("malformed inbox clears")
                if (echoed != nonce) return dropped("forged inbox clears")
                events.cleared(clear)
            }

            else -> {
                bar(intent)
                fires(intent)
                settings(intent)
            }
        }
    }

    // The settings the plugins offer, with the hand-off's nonce. Each refusal is a fixed phrase, never content.
    private fun settings(intent: Intent) {
        when (intent.action) {
            SettingsApi.OFFER -> {
                val (offer, nonce) =
                    SettingsApi.decodeOffer(extras(intent, SettingsApi.OFFER_KEYS)) ?: return dropped("malformed setting offers")
                when (settings.offer(offer, nonce)) {
                    Verdict.TAKEN -> {}

                    Verdict.FORGED -> {
                        dropped("forged setting offers")
                    }

                    Verdict.RATE -> {
                        dropped("setting offers over rate")
                    }

                    Verdict.VERSION -> {
                        dropped("setting offers of an unknown version")
                    }

                    Verdict.FULL -> {
                        dropped("setting offers past the cap")
                    }

                    Verdict.CLAIMED -> {
                        dropped("changed setting offers")
                    }

                    else -> {
                        dropped("further setting offers")
                    } // reported already: past the rate or an unknown version
                }
            }

            SettingsApi.WITHDRAW -> {
                val (provider, nonce) =
                    SettingsApi.decodeWithdraw(extras(intent, SettingsApi.WITHDRAW_KEYS)) ?: return dropped("malformed setting withdrawals")
                if (settings.withdraw(provider, nonce) == Verdict.FORGED) dropped("forged setting withdrawals")
            }

            SettingsApi.PICK_RESULT -> {
                val result =
                    SettingsApi.decodePickResult(extras(intent, SettingsApi.PICK_RESULT_KEYS))
                        ?: return dropped("malformed setting pick results")
                refused(settings.pickResult(result), "setting pick results", absent = "for no pick held")
            }
        }
    }

    // The fires plugins' messages, with the hand-off's nonce.
    private fun fires(intent: Intent) {
        when (intent.action) {
            FiresApi.OFFER -> {
                val (offer, nonce) = FiresApi.decodeOffer(extras(intent, FiresApi.OFFER_KEYS)) ?: return dropped("malformed fires offers")
                refused(fires.offer(offer, nonce), "fires offers")
            }

            FiresApi.WITHDRAW -> {
                val (withdraw, nonce) =
                    FiresApi.decodeWithdraw(extras(intent, FiresApi.WITHDRAW_KEYS)) ?: return dropped("malformed fires withdrawals")
                refused(fires.withdraw(withdraw, nonce), "fires withdrawals")
            }

            FiresApi.FORM_RESULT -> {
                val result =
                    FiresApi.decodeFormResult(extras(intent, FiresApi.FORM_RESULT_KEYS)) ?: return dropped("malformed fires form results")
                refused(fires.formResult(result), "fires form results", absent = "for no call held")
            }

            FiresApi.STATUS -> {
                val (status, nonce) =
                    FiresApi.decodeStatus(extras(intent, FiresApi.STATUS_KEYS))
                        ?: return dropped("malformed fires statuses")
                refused(fires.status(status, nonce), "fires statuses", absent = "for none held")
            }

            FiresApi.OPEN -> {
                val (open, echoed) = FiresApi.decodeOpen(extras(intent, FiresApi.OPEN_KEYS)) ?: return dropped("malformed fires opens")
                if (echoed != nonce) return dropped("forged fires opens")
                fireSheet.open(open.uid, open.provider)
            }
        }
    }

    // The thumb bar's messages, with the hand-off's nonce.
    private fun bar(intent: Intent) {
        when (intent.action) {
            BarApi.OFFER -> {
                val (offer, nonce) = BarApi.decodeOffer(extras(intent, BarApi.OFFER_KEYS)) ?: return dropped("malformed bar offers")
                val verdict = bar.offer(offer, nonce)
                refused(verdict, "bar offers")
                bar.missing(offer, verdict)?.let { log.info(it) }
            }

            BarApi.WITHDRAW -> {
                val (withdraw, nonce) =
                    HandoffApi.decodeWithdraw(extras(intent, BarApi.WITHDRAW_KEYS)) ?: return dropped("malformed bar withdrawals")
                refused(bar.withdraw(withdraw, nonce), "bar withdrawals")
            }

            BarApi.BADGE -> {
                val (badge, nonce) = BarApi.decodeBadge(extras(intent, BarApi.BADGE_KEYS)) ?: return dropped("malformed bar badges")
                refused(bar.badge(badge, nonce), "bar badges")
            }
        }
    }

    private fun dropped(kind: String) = refusals.note(kind)

    private companion object {
        const val MS_PER_S = 1_000L
    }

    // A refusal of [what], e.g. `offers`. DROPPED: past a limit the registry reported once, or over its count of providers.
    // ABSENT reads [absent]: the bar badge's words unless a fires status or form result says its own.
    private fun refused(
        verdict: Verdict,
        what: String,
        absent: String = "for no button",
    ) {
        val kind =
            when (verdict) {
                Verdict.TAKEN, Verdict.HELD -> return
                Verdict.FORGED -> "forged $what"
                Verdict.DROPPED -> "further $what"
                Verdict.VERSION -> "$what of another version"
                Verdict.RATE -> "$what over the rate"
                Verdict.FULL -> "$what over the caps"
                Verdict.SECOND -> "$what of a provider with one"
                Verdict.ROOM -> "$what with no room"
                Verdict.CLAIMED -> "$what for a topic held"
                Verdict.RESERVED -> "$what with a reserved name or icon"
                Verdict.UNKNOWN -> "$what with an icon ATAK lacks"
                Verdict.ABSENT -> "$what $absent"
                Verdict.ILLEGAL -> "$what that are no legal next state"
            }
        refusals.note(kind)
    }
}

/**
 * Asks every provider to offer again, with [registry]'s nonce: at start, when the menu opens, after a miss and with
 * every tap on a bar button. Never in answer to a provider's message, so no exchange with one loops.
 */
internal fun discover(registry: HandoffRegistry) = broadcast(HandoffApi.DISCOVER, registry.discovery())

/**
 * A fresh token for the bus (`contract/IN-ATAK.md`, Trust): 32 lower-case hex characters, the 122 random bits of a
 * UUIDv4, which come from SecureRandom. Never logged.
 */
internal fun newToken(): String = UUID.randomUUID().toString().replace("-", "")

/** Sends [extras] as [action] on ATAK's in-process bus. */
internal fun broadcast(
    action: String,
    extras: Map<String, String>,
) {
    val intent = Intent(action)
    extras.forEach { (key, value) -> intent.putExtra(key, value) }
    AtakBroadcast.getInstance().sendBroadcast(intent)
}

/**
 * The extras of a message could not be read: an extra that cannot be unparcelled makes `getStringExtra` throw. Not a
 * RuntimeException, so that nothing which catches those can take it for ODMain's own failure.
 */
private class UnreadableExtras : Exception()

/** The listed [keys] of [intent] that hold a String, and nothing else; [UnreadableExtras] when one cannot be read. */
private fun extras(
    intent: Intent,
    keys: Set<String>,
): Map<String, String> =
    try {
        keys.mapNotNull { key -> intent.getStringExtra(key)?.let { key to it } }.toMap()
    } catch (_: RuntimeException) {
        throw UnreadableExtras()
    }
