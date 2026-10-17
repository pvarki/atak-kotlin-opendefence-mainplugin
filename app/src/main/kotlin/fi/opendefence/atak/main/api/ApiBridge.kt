package fi.opendefence.atak.main.api

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.atakmap.android.ipc.AtakBroadcast
import fi.opendefence.atak.main.core.handoff.Call
import fi.opendefence.atak.main.core.handoff.CallState
import fi.opendefence.atak.main.core.handoff.HandoffApi
import fi.opendefence.atak.main.core.handoff.HandoffRegistry
import fi.opendefence.atak.main.core.handoff.Verdict
import java.util.UUID

/**
 * ODMain's end of the family API (`contract/IN-ATAK.md`) on AtakBroadcast, ATAK's in-process bus, never a system
 * broadcast. Of each message it copies only the extras [HandoffApi] lists, with getStringExtra, for `:core` to decode:
 * it never reads a Parcelable or Serializable extra and never walks the Bundle. Each message is handled on its own, and
 * one that fails is dropped whole. Every refusal is counted for the AUDIT log, by kind, never with content. Any app on
 * the device can put a message on this bus, so an OFFER or WITHDRAW without this start's nonce, or a result without its
 * call's key, counts as forged.
 */
internal class ApiBridge(
    private val registry: HandoffRegistry,
    /** ODMain's own version, for PING. */
    version: String,
    private val refusals: Refusals,
    private val events: Events,
) {
    /** What the bridge tells the rest of ODMain, on the thread ATAK delivers broadcasts on. */
    interface Events {
        /** A provider reported [state] on a [call] ODMain issued; each state once. */
        fun result(
            call: Call,
            state: CallState,
        )

        /** The WORKS WITH rows changed: an offer came, went or changed, or a provider answered again. */
        fun changed()
    }

    private val ver = version.takeIf(HandoffApi::isVer)
    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                val message = intent ?: return
                val before = registry.entries()
                try {
                    handle(message)
                } catch (_: RuntimeException) {
                    dropped("unreadable messages") // e.g. extras that cannot be read
                }
                if (registry.entries() != before) events.changed()
            }
        }

    fun start() {
        val filter =
            AtakBroadcast.DocumentedIntentFilter().apply {
                addAction(HandoffApi.OFFER, "A family plugin offers to act on marks")
                addAction(HandoffApi.WITHDRAW, "A family plugin takes back its offers")
                addAction(HandoffApi.RESULT, "A family plugin reports on a hand-off")
                addAction(HandoffApi.PING, "A plugin asks whether ODMain is here")
            }
        AtakBroadcast.getInstance().registerReceiver(receiver, filter)
        discover(registry)
    }

    fun stop() = AtakBroadcast.getInstance().unregisterReceiver(receiver)

    private fun handle(intent: Intent) {
        when (intent.action) {
            HandoffApi.OFFER -> {
                val (offer, nonce) = HandoffApi.decodeOffer(extras(intent, HandoffApi.OFFER_KEYS)) ?: return dropped("malformed offers")
                refused(registry.offer(offer, nonce))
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
        }
    }

    private fun dropped(kind: String) = refusals.note(kind)

    // DROPPED: past a limit the registry reported once, or over its count of providers.
    private fun refused(verdict: Verdict) {
        val kind =
            when (verdict) {
                Verdict.TAKEN -> return
                Verdict.FORGED -> "forged offers"
                Verdict.DROPPED -> "further offers"
                Verdict.VERSION -> "offers of another version"
                Verdict.RATE -> "offers over the rate"
                Verdict.FULL -> "offers over the caps"
                Verdict.CLAIMED -> "offers for a topic held"
            }
        refusals.note(kind)
    }
}

/**
 * Asks every provider to offer again, with [registry]'s nonce: at start, when the menu opens and after a miss. Never in
 * answer to a provider's message, so no exchange with one loops.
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

/** The listed [keys] of [intent] that hold a String, and nothing else. */
private fun extras(
    intent: Intent,
    keys: Set<String>,
): Map<String, String> = keys.mapNotNull { key -> intent.getStringExtra(key)?.let { key to it } }.toMap()
