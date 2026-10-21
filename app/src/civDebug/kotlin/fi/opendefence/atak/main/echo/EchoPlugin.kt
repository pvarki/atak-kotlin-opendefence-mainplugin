package fi.opendefence.atak.main.echo

import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.graphics.drawable.Drawable
import android.view.View
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.atak.plugins.impl.PluginContextProvider
import com.atakmap.android.ipc.AtakBroadcast
import com.atakmap.android.maps.MapView
import com.atakmap.coremap.filesystem.FileSystemUtils
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.api.newToken
import fi.opendefence.atak.main.core.handoff.BarApi
import fi.opendefence.atak.main.core.handoff.BarBadge
import fi.opendefence.atak.main.core.handoff.BarOffer
import fi.opendefence.atak.main.core.handoff.CallResult
import fi.opendefence.atak.main.core.handoff.CallState
import fi.opendefence.atak.main.core.handoff.HandoffApi
import fi.opendefence.atak.main.core.handoff.Offer
import fi.opendefence.atak.main.core.handoff.Withdraw
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.parseSidc
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.plugin.IPlugin
import gov.tak.api.plugin.IServiceController
import gov.tak.api.ui.IHostUIService
import gov.tak.api.ui.ToolbarItem
import gov.tak.api.ui.ToolbarItemAdapter
import gov.tak.platform.marshal.MarshalManager

/**
 * Echo, a family plugin for debug builds only, to test ODMain's hand-off against: it speaks the real broadcasts of
 * `contract/IN-ATAK.md` under topic `example`. It takes ODMain's nonce only from the reply to its own PING, sent at
 * start and for a DISCOVER with another nonce, offers on every DISCOVER and withdraws at stop with that nonce, acts
 * only on a hand-off with its own key, and opens a plain sheet that replies `cancel` or `sent`. The sheet also sets how
 * Echo answers the next hand-off (at once, after 2 s or 5 s, not at all for three hand-offs, ODMain's miss limit, or by
 * withdrawing 1 s or 4 s in, as a provider that stops mid-call), withdraws its offers until the next DISCOVER, and adds
 * a second topic, for the chooser.
 *
 * It also has a thumb bar button ("Echo", the icon of its own toolbar item) with a badge it counts up on each tap, and
 * that toolbar item, opened from ATAK's tools, sends one forged bar offer and one named as ODMain's Inbox, which ODMain
 * refuses. Never in a release build: the civRelease scan lists none of its classes.
 */
class EchoPlugin(
    services: IServiceController,
) : IPlugin {
    private val context: Context = requireNotNull(services.getService(PluginContextProvider::class.java)).pluginContext
    private val ui: IHostUIService? = services.getService(IHostUIService::class.java)

    // Echo's key, new at each start: it acts only on a hand-off that carries it, and echoes it in every result.
    private val key = newToken()
    private val offer =
        Offer(
            provider = PROVIDER,
            topic = Topic(TOPIC),
            label = context.getString(R.string.echo_label),
            labelFi = context.getString(R.string.echo_label_fi),
            app = context.getString(R.string.echo_label),
            symbol = requireNotNull(parseSidc("10031000001211000000")),
            accepts = setOf(Identity.HOSTILE, Identity.UNKNOWN),
            appVersion = "1.0.0",
            key = key,
        )

    // A second topic, for the chooser: off until the sheet turns it on.
    private val second = offer.copy(topic = Topic(SECOND), label = "Echo 2", labelFi = "Kaiku 2")
    private var two = false

    // Its thumb bar button, drawn with the icon of its own toolbar item, and the badge's count.
    private val barOffer =
        BarOffer(
            provider = PROVIDER,
            topic = Topic(BAR_TOPIC),
            label = context.getString(R.string.echo_label),
            labelFi = context.getString(R.string.echo_label_fi),
            app = context.getString(R.string.echo_label),
            icon = PROVIDER,
            appVersion = "1.0.0",
            key = key,
        )
    private var count = 1
    private var item: ToolbarItem? = null

    // ODMain's nonce, from the reply to Echo's own PING: Echo sends no OFFER or WITHDRAW without one.
    private var nonce: String? = null

    // The id of Echo's latest PING, a fresh token: no app outside ATAK's process can read or guess it, so a reply
    // that carries it came from inside ATAK.
    private var ping: String? = null
    private var mode = Mode.AT_ONCE
    private var silent = 0
    private var sheet: Dialog? = null
    private val timers = mutableListOf<Runnable>()

    /** How Echo answers the next hand-off. */
    private enum class Mode(
        val label: String,
        val delayMs: Long,
    ) {
        AT_ONCE("at once", 0),
        SLOW("after 2 s", 2_000),
        SLOWER("after 5 s", 5_000),
        SILENT("silent ×3", -1),
        GONE("withdraws at 1 s", 1_000),
        GONE_LATE("withdraws at 4 s", 4_000),
    }

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                ignored: Context?,
                intent: Intent?,
            ) {
                when (intent?.action) {
                    HandoffApi.DISCOVER -> discovered(intent)
                    HandoffApi.PING_RESULT -> pinged(intent)
                    HandoffApi.HANDOFF -> handoff(intent)
                    BarApi.TAP -> tapped(intent)
                }
            }
        }

    private var on = false

    override fun onStart() {
        // Off unless a tester asks for it, so a debug build on a real phone shows no test provider.
        if (!FileSystemUtils.getItem(SWITCH).exists()) return
        on = true
        val filter =
            AtakBroadcast.DocumentedIntentFilter().apply {
                addAction(HandoffApi.DISCOVER, "ODMain asks for offers")
                addAction(HandoffApi.PING_RESULT, "ODMain answers a PING")
                addAction(HandoffApi.HANDOFF, "ODMain hands a mark on")
                addAction(BarApi.TAP, "ODMain tells of a tap on Echo's thumb bar button")
            }
        AtakBroadcast.getInstance().registerReceiver(receiver, filter)
        // Before any bar offer: ODMain draws the button with this item's icon, as ATAK holds it.
        item = toolbarItem().also { ui?.addToolbarItem(it) }
        // ODMain's last DISCOVER may have gone out before Echo listened: the reply carries the nonce.
        ping()
    }

    // Any app can forge a DISCOVER, so it is only a cue: Echo offers with the nonce it holds, and PINGs for any other.
    // A forged one costs a PING and changes nothing.
    private fun discovered(intent: Intent) {
        val sent = intent.getStringExtra("nonce")
        if (sent != null && sent == nonce) offer() else ping()
    }

    private fun ping() {
        val id = newToken()
        ping = id
        send(HandoffApi.PING, mapOf("v" to "${HandoffApi.VERSION}", "id" to id))
    }

    // Only the reply to Echo's latest PING, once.
    private fun pinged(intent: Intent) {
        val id = ping ?: return
        if (intent.getStringExtra("id") != id) return
        nonce = intent.getStringExtra("nonce")?.takeIf(HandoffApi::isToken) ?: return
        ping = null
        offer()
    }

    private fun offer() {
        val nonce = nonce ?: return
        send(HandoffApi.OFFER, HandoffApi.encode(offer, nonce))
        if (two) send(HandoffApi.OFFER, HandoffApi.encode(second, nonce))
        send(BarApi.OFFER, BarApi.encode(barOffer, nonce))
        badge(nonce) // ODMain keeps no count across a WITHDRAW or its own restart
    }

    private fun badge(nonce: String) = send(BarApi.BADGE, BarApi.encode(BarBadge(PROVIDER, Topic(BAR_TOPIC), count), nonce))

    // A tap on Echo's bar button, checked as a hand-off is: Echo counts it on its badge, 0 hiding it, and says so.
    private fun tapped(intent: Intent) {
        if (intent.getStringExtra("provider") != PROVIDER || intent.getStringExtra("key") != key) return
        if (intent.getStringExtra("topic") != BAR_TOPIC || intent.getStringExtra("call")?.let(HandoffApi::isToken) != true) return
        val nonce = nonce ?: return
        count = (count + 1) % BADGE_CYCLE
        badge(nonce)
        Toast.makeText(MapView.getMapView().context, context.getString(R.string.echo_tapped, count), Toast.LENGTH_SHORT).show()
    }

    // Two bar offers ODMain must refuse: one without this start's nonce, and one named as ODMain's Inbox.
    private fun misbehave() {
        val nonce = nonce ?: return
        val bad = barOffer.copy(topic = Topic("bad"))
        send(BarApi.OFFER, BarApi.encode(bad, newToken()))
        send(BarApi.OFFER, BarApi.encode(bad.copy(label = "Inbox", labelFi = "Saapuneet"), nonce))
        Toast.makeText(MapView.getMapView().context, context.getString(R.string.echo_misbehaved), Toast.LENGTH_SHORT).show()
    }

    private fun toolbarItem(): ToolbarItem =
        ToolbarItem
            .Builder(
                context.getString(R.string.echo_label),
                MarshalManager.marshal(context.getDrawable(R.drawable.ic_echo), Drawable::class.java, Bitmap::class.java),
            ).setIdentifier(PROVIDER)
            .setListener(
                object : ToolbarItemAdapter() {
                    override fun onClick(item: ToolbarItem) = misbehave()
                },
            ).build()

    override fun onStop() {
        if (!on) return
        on = false
        withdraw()
        nonce?.let { send(BarApi.WITHDRAW, HandoffApi.encode(Withdraw(PROVIDER), it)) }
        item?.let { ui?.removeToolbarItem(it) }
        item = null
        AtakBroadcast.getInstance().unregisterReceiver(receiver)
        timers.forEach { MapView.getMapView()?.removeCallbacks(it) }
        timers.clear()
        sheet?.dismiss()
    }

    // Reads only the extras it needs, as the contract asks of a provider, and checks them: without its key, any app
    // could have sent it.
    private fun handoff(intent: Intent) {
        if (intent.getStringExtra("provider") != PROVIDER || intent.getStringExtra("key") != key) return
        val call = intent.getStringExtra("call")?.takeIf(HandoffApi::isToken) ?: return
        if (intent.getStringExtra("topic") !in setOf(TOPIC, SECOND)) return
        val uid = intent.getStringExtra("uid")?.takeIf(::isUid) ?: return
        val what = intent.getStringExtra("name") ?: intent.getStringExtra("type").orEmpty()
        val answer = mode
        if (answer == Mode.SILENT) {
            if (++silent >= SILENT_TIMES) {
                silent = 0
                mode = Mode.AT_ONCE
            }
            return
        }
        if (answer == Mode.GONE || answer == Mode.GONE_LATE) {
            mode = Mode.AT_ONCE
            later(answer.delayMs) { withdraw() }
            return
        }
        later(answer.delayMs) { open(call, context.getString(R.string.echo_target, what, uid)) }
    }

    private fun open(
        call: String,
        target: String,
    ) {
        sheet?.dismiss() // a second hand-off replaces the first, which is cancelled
        var answered = false
        val reply = { state: CallState ->
            if (!answered) send(HandoffApi.RESULT, HandoffApi.encode(CallResult(call, state, key)))
            answered = true
        }
        val dialog = Dialog(MapView.getMapView().context).apply { requestWindowFeature(Window.FEATURE_NO_TITLE) }
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val pad = (16 * context.resources.displayMetrics.density).toInt()
                setPadding(pad, pad, pad, pad)
                addView(TextView(context).apply { text = target })
                addView(
                    row(
                        button(context.getString(R.string.echo_cancel)) {
                            reply(CallState.CANCEL)
                            dialog.dismiss()
                        },
                        button(context.getString(R.string.echo_send)) {
                            reply(CallState.SENT)
                            // Text, not an id: a toast resolves ids in ATAK's resources.
                            Toast.makeText(MapView.getMapView().context, context.getString(R.string.echo_sent), Toast.LENGTH_SHORT).show()
                            dialog.dismiss()
                        },
                    ),
                )
                lateinit var next: Button
                next =
                    button(context.getString(R.string.echo_next, mode.label)) {
                        mode = Mode.entries[(mode.ordinal + 1) % Mode.entries.size]
                        next.text = context.getString(R.string.echo_next, mode.label)
                    }
                addView(row(next, button(context.getString(R.string.echo_withdraw)) { withdraw() }))
                lateinit var toggle: Button
                toggle =
                    button(context.getString(R.string.echo_two, two)) {
                        two = !two
                        if (two) offer() else withdraw(SECOND)
                        toggle.text = context.getString(R.string.echo_two, two)
                    }
                addView(toggle)
            }
        dialog.setContentView(body)
        dialog.setCanceledOnTouchOutside(false) // a touch outside never closes a sheet that can send
        dialog.setOnDismissListener(
            object : DialogInterface.OnDismissListener {
                override fun onDismiss(closed: DialogInterface) {
                    reply(CallState.CANCEL)
                    if (sheet === dialog) sheet = null
                }
            },
        )
        sheet = dialog
        dialog.show()
        send(HandoffApi.RESULT, HandoffApi.encode(CallResult(call, CallState.OPEN, key)))
    }

    /** Takes back the offer under [topic], or every offer. */
    private fun withdraw(topic: String? = null) {
        val nonce = nonce ?: return
        send(HandoffApi.WITHDRAW, HandoffApi.encode(Withdraw(PROVIDER, topic?.let { Topic(it) }), nonce))
    }

    private fun row(vararg views: View) =
        LinearLayout(context).apply {
            views.forEach { addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)) }
        }

    private fun button(
        label: String,
        onClick: () -> Unit,
    ) = Button(context).apply {
        text = label
        isAllCaps = false
        setOnClickListener(
            object : View.OnClickListener {
                override fun onClick(v: View) = onClick()
            },
        )
    }

    private fun later(
        ms: Long,
        then: () -> Unit,
    ) {
        val timer =
            object : Runnable {
                override fun run() {
                    timers.remove(this)
                    then()
                }
            }
        timers.add(timer)
        MapView.getMapView()?.postDelayed(timer, ms)
    }

    private fun send(
        action: String,
        extras: Map<String, String>,
    ) {
        val intent = Intent(action)
        extras.forEach { (key, value) -> intent.putExtra(key, value) }
        AtakBroadcast.getInstance().sendBroadcast(intent)
    }

    private companion object {
        // An empty file in ATAK's folder, e.g. /sdcard/atak/odmain-echo, turns Echo on (adb push, then restart ATAK).
        const val SWITCH = "odmain-echo"

        const val PROVIDER = "fi.opendefence.atak.main.echo"
        const val TOPIC = "example"
        const val SECOND = "example-two"
        const val BAR_TOPIC = "echo"
        const val BADGE_CYCLE = 5 // 1, 2, 3, 4, then none
        const val SILENT_TIMES = 3
    }
}
