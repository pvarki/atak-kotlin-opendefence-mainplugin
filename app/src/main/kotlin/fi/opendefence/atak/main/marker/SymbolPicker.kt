package fi.opendefence.atak.main.marker

import android.app.AlertDialog
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.fromSymbolTable
import gov.tak.api.symbology.ShapeType
import gov.tak.platform.symbology.SymbologyProvider
import java.util.EnumSet

/** A symbol the picker offers, with its label. An ORBAT unit also has its own mark uid: placing it again moves it. */
internal data class Favourite(
    val symbol: MilSymbol,
    val label: String,
    val uid: String? = null,
)

/** What tapping the marker opens: the favourites as tiles, and a search over every point symbol ATAK knows. */
internal class SymbolPicker(
    private val context: Context,
    private val engine: MarkerEngine,
) {
    fun show(
        favourites: List<Favourite>,
        identity: Identity,
        onPick: (Favourite) -> Unit,
    ) {
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val searchBox =
            EditText(context).apply {
                hint = context.getString(R.string.search_symbols)
                setSingleLine()
                imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            }
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                val pad = engine.dp(12)
                setPadding(pad, pad, pad, pad)
                addView(searchBox)
                addView(
                    ScrollView(context).apply { addView(grid) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, engine.dp(GRID_DP)),
                )
            }
        val shown = AlertDialog.Builder(MapView.getMapView().context).setView(body).create()

        fun fill(options: List<Favourite>) {
            grid.removeAllViews()
            options.chunked(COLUMNS).forEach { chunk ->
                val line =
                    LinearLayout(context).apply {
                        weightSum = COLUMNS.toFloat()
                        isBaselineAligned = false
                    }
                chunk.forEach { option ->
                    val tile =
                        engine.tile(option.symbol.sidc, option.label, TILE_DP) {
                            shown.dismiss()
                            onPick(option)
                        }
                    line.addView(tile, engine.cellParams(1f))
                }
                grid.addView(line, engine.rowParams())
            }
        }
        searchBox.addTextChangedListener(
            object : TextWatcher {
                override fun afterTextChanged(text: Editable) {
                    val query = text.toString().trim()
                    fill(if (query.length < 2) favourites else search(query, identity))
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
        fill(favourites)
        shown.show()
        shown.window?.setLayout(engine.dialogWidth(WIDTH_DP), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun search(
        query: String,
        identity: Identity,
    ): List<Favourite> {
        val table = SymbologyProvider.getProviderFromSymbol(PLAIN_UNIT)?.symbolTable ?: return emptyList()
        return table
            .find(query, EnumSet.of(ShapeType.Point))
            // The full name says what a bare "Light" is: "Tank, Light".
            .mapNotNull { found -> fromSymbolTable(found.code, identity)?.let { Favourite(it, found.fullName) } }
            .distinctBy { it.symbol.sidc }
            .take(MAX_RESULTS)
    }

    private companion object {
        const val WIDTH_DP = 440
        const val GRID_DP = 220
        const val TILE_DP = 40
        const val COLUMNS = 4
        const val MAX_RESULTS = 24
        const val PLAIN_UNIT = "10031000000000000000" // any APP-6D code finds the APP-6D provider
    }
}
