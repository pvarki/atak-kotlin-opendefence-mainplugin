package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.drawable.Drawable
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.ui.IHostUIService
import gov.tak.api.ui.Pane
import gov.tak.api.ui.PaneBuilder
import gov.tak.api.ui.ToolbarItem
import gov.tak.api.ui.ToolbarItemAdapter
import gov.tak.platform.marshal.MarshalManager

/**
 * What every marker tool has: a toolbar item with a stable identifier (role loadouts refer to it, spike S0-4), a pane
 * that tools fill in [render], and the place-then-card flow. A tool only decides what to offer.
 */
internal abstract class MarkerTool(
    protected val context: Context,
    private val ui: IHostUIService?,
    protected val engine: MarkerEngine,
    title: Int,
    icon: Int,
    identifier: String,
) {
    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(context).apply { addView(content) }
    private var pane: Pane? = null
    private var waitingFor: String? = null

    val toolbarItem: ToolbarItem =
        ToolbarItem
            .Builder(context.getString(title), MarshalManager.marshal(context.getDrawable(icon), Drawable::class.java, Bitmap::class.java))
            .setIdentifier(identifier)
            .setListener(
                // An object, not a SAM lambda: lambdas break in release builds.
                object : ToolbarItemAdapter() {
                    override fun onClick(item: ToolbarItem) = show()
                },
            ).build()

    /** Rebuilds the pane, e.g. after admin config changed. */
    fun refresh() {
        content.removeAllViews()
        waitingFor?.let {
            content.addView(
                TextView(context).apply { text = context.getString(fi.opendefence.atak.main.R.string.tap_map, it) },
            )
        }
        render(content)
    }

    fun stop() {
        engine.stop()
        pane?.let { ui?.closePane(it) }
        pane = null
    }

    protected abstract fun render(into: LinearLayout)

    /** Waits for one map tap, then sends [placeable] there and shows the card. */
    protected fun place(placeable: Placeable) {
        waitingFor = placeable.label
        refresh()
        engine.arm { at ->
            waitingFor = null
            engine.send(placeable, at)
            showCard()
        }
    }

    /** Sends [placeable] at once, e.g. "my unit here", and shows the card. */
    protected fun sendNow(
        placeable: Placeable,
        at: com.atakmap.coremap.maps.coords.GeoPoint,
    ) {
        engine.send(placeable, at)
        showCard()
    }

    protected fun heading(
        into: LinearLayout,
        text: String,
    ) = into.addView(TextView(context).apply { this.text = text })

    protected fun grid(
        into: LinearLayout,
        columns: Int,
    ): Grid = Grid(into, columns)

    /** Equal-width cells in rows of [columns], so long labels wrap instead of pushing the pane wider. */
    protected inner class Grid(
        private val into: LinearLayout,
        private val columns: Int,
    ) {
        private var row: LinearLayout? = null
        private var count = 0

        fun cell(view: android.view.View) {
            val current =
                row.takeIf { count % columns != 0 }
                    ?: LinearLayout(context)
                        .apply {
                            orientation = LinearLayout.HORIZONTAL
                            weightSum = columns.toFloat() // the last row keeps the same cell width
                        }.also {
                            into.addView(
                                it,
                                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
                            )
                            row = it
                        }
            current.addView(view, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            count++
        }
    }

    private fun showCard() {
        content.removeAllViews()
        content.addView(engine.justPlacedCard(::refresh))
    }

    private fun show() {
        val host = ui ?: return
        refresh()
        val shown =
            pane ?: PaneBuilder(scroll)
                .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, 0.4)
                .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, 0.8)
                .build()
                .also { pane = it }
        if (!host.isPaneVisible(shown)) host.showPane(shown, null)
    }
}
