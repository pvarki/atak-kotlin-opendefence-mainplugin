package fi.opendefence.atak.main.marker

import android.app.Dialog
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.palette.Favourite
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.UnitType
import fi.opendefence.atak.main.core.symbol.fromSymbolTable
import gov.tak.api.symbology.ShapeType
import gov.tak.platform.symbology.SymbologyProvider
import java.util.EnumSet

/**
 * What tapping the marker opens: the favourites as tiles, and a search over every point symbol ATAK knows. For an
 * ORBAT unit, only friendly land unit types.
 */
internal class SymbolPicker(
    private val context: Context,
    private val look: Look,
) {
    private val labels = MarkerLabels(context)

    fun show(
        favourites: List<Favourite>,
        identity: Identity,
        onPick: (Favourite) -> Unit,
    ) {
        open(context.getString(R.string.search_symbols), favourites, { search(it, identity) }, onPick)
    }

    /**
     * Friendly land unit types drawn at [echelon]: the common ones as tiles before any typing, so gloves need no
     * keyboard, then what a search finds among ODMain's types, Finnish words included, and with [table], among the
     * land units of ATAK's symbol table too. Without it, every pick has its [Favourite.type].
     */
    fun showUnitTypes(
        echelon: Echelon,
        table: Boolean,
        onPick: (Favourite) -> Unit,
    ) {
        val finnish = context.resources.getBoolean(R.bool.labels_in_finnish)
        val types = { list: List<UnitType> ->
            list.map { Favourite(it.symbol(echelon), if (finnish) it.finnishLabel else it.label, type = it) }
        }
        val search = { query: String ->
            val atak = if (table) search(query, Identity.FRIEND).filter { it.symbol.isUnit } else emptyList()
            (types(UnitType.search(query)) + atak.map { it.copy(symbol = it.symbol.copy(echelon = echelon)) })
                .distinctBy { it.symbol.type }
                .take(MAX_RESULTS)
        }
        // The tiles first: the keyboard only once the field is tapped.
        open(context.getString(R.string.search_unit_types), types(UnitType.COMMON), search, onPick, HIDDEN)
    }

    // A search field over tiles, titled with its [hint], as ask's sheet is: [initial] until two letters are typed, then
    // what [search] finds; [keyboard] as sheet's.
    private fun open(
        hint: String,
        initial: List<Favourite>,
        search: (String) -> List<Favourite>,
        onPick: (Favourite) -> Unit,
        keyboard: Int = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED,
    ) {
        val results = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val searchBox =
            look.field(hint).apply {
                imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            }
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.fieldRow(searchBox))
                addView(
                    ScrollView(context).apply { addView(results) },
                    // As tall as the results: the sheet fits a few favourites, and scrolls a long search.
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }
        lateinit var sheet: Dialog

        fun fill(options: List<Favourite>) {
            results.removeAllViews()
            val tiles =
                options.map { option ->
                    look.tile(option.symbol.sidc, labels.favourite(option), TILE_DP) {
                        sheet.dismiss()
                        onPick(option)
                    }
                }
            results.addView(look.grid(tiles, COLUMNS))
        }
        // A search draws up to [MAX_RESULTS] symbols: it runs once typing pauses for [SEARCH_MS], not per keystroke.
        val searchLater =
            object : Runnable {
                override fun run() {
                    val query = searchBox.text.toString().trim()
                    fill(if (query.length < 2) initial else search(query))
                }
            }
        searchBox.addTextChangedListener(
            object : TextWatcher {
                override fun afterTextChanged(text: Editable) {
                    val map = MapView.getMapView() ?: return searchLater.run()
                    map.removeCallbacks(searchLater)
                    map.postDelayed(searchLater, SEARCH_MS)
                }

                override fun beforeTextChanged(
                    text: CharSequence,
                    start: Int,
                    count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    text: CharSequence,
                    start: Int,
                    before: Int,
                    count: Int,
                ) = Unit
            },
        )
        // The hint stays above the field once there is text. A search still waiting never runs once the sheet closes.
        sheet = look.sheet(body, WIDTH_DP, hint, keyboard, onClose = { MapView.getMapView()?.removeCallbacks(searchLater) })
        fill(initial)
    }

    private fun search(
        query: String,
        identity: Identity,
    ): List<Favourite> {
        val table = SymbologyProvider.getProviderFromSymbol(forAtak(PLAIN_UNIT))?.symbolTable ?: return emptyList()
        return table
            .find(query, EnumSet.of(ShapeType.Point))
            // The full name says what a bare "Light" is: "Tank, Light".
            .mapNotNull { found -> fromSymbolTable(found.code, identity)?.let { Favourite(it, found.fullName) } }
            .distinctBy { it.symbol.sidc }
            .take(MAX_RESULTS)
    }

    private companion object {
        const val WIDTH_DP = 440
        const val HIDDEN = WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
        const val TILE_DP = 40
        const val COLUMNS = 4
        const val MAX_RESULTS = 24
        const val SEARCH_MS = 250L
        const val PLAIN_UNIT = "10031000000000000000" // any code finds the provider of this line's version
    }
}
