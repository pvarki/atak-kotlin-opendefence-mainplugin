package fi.opendefence.atak.main.admin

import android.content.Context
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import com.atakmap.android.maps.MapView
import com.atakmap.android.menu.MapMenuReceiver
import com.atakmap.android.toolbar.ToolManagerBroadcastReceiver
import fi.opendefence.atak.main.core.sheet.PageStack
import fi.opendefence.atak.main.marker.BackKey
import fi.opendefence.atak.main.marker.Look
import gov.tak.api.ui.IHostUIService
import gov.tak.api.ui.Pane
import gov.tak.api.ui.PaneBuilder

/** A page of the admin pane: its title in the header, read again at each draw, and what it shows in [fill]. */
internal interface AdminPage {
    fun title(): String

    fun fill(body: LinearLayout)
}

/**
 * ODMain's menu as one of ATAK's panes, like OpenDefence Voice's: half the screen beside the map, ATAK's handle above
 * it to hide it, and a stack of pages in it with the menu at the bottom (D5). The header's ‹ goes back a page and ✕
 * closes the pane. Back goes back a page too, unless draw mode, the pen, the fire editor or a sheet is [busy], or
 * ATAK's radial menu or a tool is open; on the menu, and on a pane hidden to its handle, it is ATAK's, which closes the
 * pane. Hidden to its handle, the pane keeps its pages; closed, it opens on the menu again. Everything else opens as a
 * sheet over it.
 */
internal class AdminPane(
    context: Context,
    private val look: Look,
    private val ui: IHostUIService?,
    private val busy: () -> Boolean,
    root: AdminPage,
) {
    private val stack = PageStack(root)
    private var pane: Pane? = null
    private var visible = false // on screen, not hidden to its handle
    private var listening = false
    private val header = LinearLayout(context)
    private val body =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, look.dp(PAD_DP))
        }
    private val scroll = ScrollView(context).apply { addView(body) }
    private val view =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = look.paneBackground()
            setPadding(look.dp(PAD_DP), look.dp(TOP_DP), look.dp(PAD_DP), 0)
            addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    private val back = BackKey(::pop, active = { stack.takesBack(visible, busy() || atakTakesBack()) })
    private val lifecycle =
        object : IHostUIService.IPaneLifecycleListener {
            override fun onPaneVisible(visible: Boolean) {
                this@AdminPane.visible = visible
            }

            override fun onPaneClose() = closed()
        }

    /** Whether [page] is the one on top, e.g. to redraw it in place. */
    fun shows(page: AdminPage): Boolean = stack.top === page

    /** Shows the pane drawn afresh, on the page it was left on, or on the menu once it was closed. */
    fun show() {
        val host = ui ?: return
        val shown =
            pane ?: PaneBuilder(view)
                .setMetaValue(Pane.RELATIVE_LOCATION, Pane.Location.Default)
                .setMetaValue(Pane.PREFERRED_WIDTH_RATIO, SHARE)
                .setMetaValue(Pane.PREFERRED_HEIGHT_RATIO, SHARE)
                .build()
                .also { pane = it }
        look.guard(view) // armed: the second tap of a double tap on ATAK's menu item does nothing on the pane
        render()
        if (!host.isPaneVisible(shown)) host.showPane(shown, lifecycle)
        visible = true
        if (!listening) {
            MapView.getMapView().addOnKeyListener(back)
            listening = true
        }
    }

    /** [page] on top, scrolled to its start; a page already on the stack is gone back to. */
    fun push(page: AdminPage) {
        stack.push(page)
        turned()
    }

    /** [page] in place of the one on top, e.g. the builder that an import filled, in place of the import list. */
    fun replace(page: AdminPage) {
        stack.replace(page)
        turned()
    }

    /** Back a page, as ‹ does; nothing on the menu. */
    fun pop() {
        if (stack.pop()) turned()
    }

    /** Back to the menu alone, e.g. once TAK no longer calls this user admin: no admin page outlives that answer. */
    fun home() {
        if (stack.depth == 1) return
        stack.reset()
        turned()
    }

    /** The page on top again, e.g. after a change on a sheet over it. */
    fun refresh() = render()

    /** Closes the pane, as ✕ does; it opens on the menu next time. */
    fun close() {
        pane?.let { ui?.closePane(it) }
    }

    /** ODMain stops: the pane goes, and nothing of it stays on ATAK's screen or keys. */
    fun stop() {
        close()
        closed()
        look.unguard(view)
        pane = null
    }

    private fun closed() {
        stack.reset()
        scroll.scrollTo(0, 0) // opens on the menu's start, not where the last page was scrolled to
        visible = false
        if (listening) {
            MapView.getMapView()?.removeOnKeyListener(back)
            listening = false
        }
    }

    // ATAK's radial menu, or a tool of ATAK's or of another plugin's, takes Back: opened after the pane, their key
    // listeners come after the pane's, which would otherwise take Back from them.
    private fun atakTakesBack(): Boolean =
        MapMenuReceiver.getCurrentItem() != null || ToolManagerBroadcastReceiver.getInstance()?.activeTool != null

    private fun turned() {
        scroll.scrollTo(0, 0)
        render()
    }

    private fun render() {
        val page = stack.top
        header.removeAllViews()
        val row = look.paneHeader(page.title(), stack.previous?.title(), ::pop, ::close)
        header.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        body.removeAllViews()
        page.fill(body)
    }

    private companion object {
        const val SHARE = 0.5 // of the screen, as Voice's and the template's panes
        const val PAD_DP = 16
        const val TOP_DP = 8
    }
}
