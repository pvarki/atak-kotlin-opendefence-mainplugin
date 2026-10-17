package fi.opendefence.atak.main.echo

import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.view.View
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.atak.plugins.impl.PluginContextProvider
import com.atakmap.android.ipc.AtakBroadcast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.handoff.CallResult
import fi.opendefence.atak.main.core.handoff.CallState
import fi.opendefence.atak.main.core.handoff.HandoffApi
import fi.opendefence.atak.main.core.handoff.Offer
import fi.opendefence.atak.main.core.item.Topic
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.parseSidc
import gov.tak.api.plugin.IPlugin
import gov.tak.api.plugin.IServiceController

/**
 * Echo, a family plugin for debug builds only, to test ODMain's hand-off against: it speaks the real broadcasts of
 * `contract/IN-ATAK.md` under topic `example`, offers at start and on every DISCOVER, withdraws at stop, and opens a
 * plain sheet that replies `cancel` or `sent`. The sheet also sets how Echo answers the next hand-off (at once, after
 * 2 s or 5 s, not at all for three hand-offs, ODMain's miss limit, or by withdrawing 1 s or 4 s in, as a provider that
 * stops mid-call), withdraws its offers until the next DISCOVER, and adds a second topic, for the chooser. Never in a release build: the civRelease scan lists none of its classes.
 */
class EchoPlugin(
    services: IServiceController,
) : IPlugin {
    private val context: Context = requireNotNull(services.getService(PluginContextProvider::class.java)).pluginContext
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
        )

    // A second topic, for the chooser: off until the sheet turns it on.
    private val second = offer.copy(topic = Topic(SECOND), label = "Echo 2", labelFi = "Kaiku 2")
    private var two = false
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
                    HandoffApi.DISCOVER -> offer()
                    HandoffApi.HANDOFF -> handoff(intent)
                }
            }
        }

    override fun onStart() {
        val filter =
            AtakBroadcast.DocumentedIntentFilter().apply {
                addAction(HandoffApi.DISCOVER, "ODMain asks for offers")
                addAction(HandoffApi.HANDOFF, "ODMain hands a mark on")
            }
        AtakBroadcast.getInstance().registerReceiver(receiver, filter)
        offer()
    }

    private fun offer() {
        send(HandoffApi.OFFER, HandoffApi.encode(offer))
        if (two) send(HandoffApi.OFFER, HandoffApi.encode(second))
    }

    override fun onStop() {
        withdraw()
        AtakBroadcast.getInstance().unregisterReceiver(receiver)
        timers.forEach { MapView.getMapView()?.removeCallbacks(it) }
        timers.clear()
        sheet?.dismiss()
    }

    // Reads only the extras it needs, as the contract asks of a provider, and checks them.
    private fun handoff(intent: Intent) {
        val call = intent.getStringExtra("call")?.takeIf(HandoffApi::isCall) ?: return
        if (intent.getStringExtra("provider") != PROVIDER || intent.getStringExtra("topic") !in setOf(TOPIC, SECOND)) return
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
            if (!answered) send(HandoffApi.RESULT, HandoffApi.encode(CallResult(call, state)))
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
        send(HandoffApi.RESULT, HandoffApi.encode(CallResult(call, CallState.OPEN)))
    }

    /** Takes back the offer under [topic], or every offer. */
    private fun withdraw(topic: String? = null) =
        send(
            HandoffApi.WITHDRAW,
            mapOf("v" to "${HandoffApi.VERSION}", "provider" to PROVIDER) + listOfNotNull(topic?.let { "topic" to it }),
        )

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
        const val PROVIDER = "fi.opendefence.atak.main.echo"
        const val TOPIC = "example"
        const val SECOND = "example-two"
        const val SILENT_TIMES = 3
    }
}
