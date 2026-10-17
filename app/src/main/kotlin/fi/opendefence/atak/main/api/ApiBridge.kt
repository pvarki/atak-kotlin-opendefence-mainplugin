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

/**
 * ODMain's end of the family API (`contract/IN-ATAK.md`) on AtakBroadcast, ATAK's in-process bus, never a system
 * broadcast. Of each message it copies only the extras [HandoffApi] lists, with getStringExtra, for `:core` to decode:
 * it never reads a Parcelable or Serializable extra and never walks the Bundle. Each message is handled on its own, and
 * one that fails is dropped whole. Every refusal is counted for the AUDIT log, by kind, never with content.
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
        discover()
    }

    fun stop() = AtakBroadcast.getInstance().unregisterReceiver(receiver)

    private fun handle(intent: Intent) {
        when (intent.action) {
            HandoffApi.OFFER -> {
                val offer = HandoffApi.decodeOffer(extras(intent, HandoffApi.OFFER_KEYS)) ?: return dropped("malformed offers")
                refused(registry.offer(offer))
            }

            HandoffApi.WITHDRAW -> {
                val withdraw =
                    HandoffApi.decodeWithdraw(extras(intent, HandoffApi.WITHDRAW_KEYS)) ?: return dropped("malformed withdrawals")
                registry.withdraw(withdraw)
            }

            HandoffApi.RESULT -> {
                val result = HandoffApi.decodeResult(extras(intent, HandoffApi.RESULT_KEYS)) ?: return dropped("malformed results")
                // A call ODMain never issued, one that has ended, or a repeated state.
                val call = registry.result(result) ?: return dropped("stray results")
                events.result(call, result.state)
            }

            HandoffApi.PING -> {
                val id = HandoffApi.decodePing(extras(intent, HandoffApi.PING_KEYS)) ?: return dropped("malformed pings")
                broadcast(HandoffApi.PING_RESULT, HandoffApi.encodePingResult(id, ver ?: return))
            }
        }
    }

    private fun dropped(kind: String) = refusals.note(kind)

    // DROPPED: past a limit the registry reported once, or over its count of providers.
    private fun refused(verdict: Verdict) {
        val kind =
            when (verdict) {
                Verdict.TAKEN -> return
                Verdict.DROPPED -> "further offers"
                Verdict.VERSION -> "offers of another version"
                Verdict.RATE -> "offers over the rate"
                Verdict.FULL -> "offers over the caps"
                Verdict.CLAIMED -> "offers for a topic held"
            }
        refusals.note(kind)
    }
}

/** Asks every provider to offer again: at start, when the menu opens and after a miss. */
internal fun discover() = broadcast(HandoffApi.DISCOVER, HandoffApi.encodeDiscover())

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
