package fi.opendefence.atak.main.marker

import android.app.Dialog
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.fromSymbolTable
import gov.tak.api.symbology.ShapeType
import gov.tak.platform.symbology.SymbologyProvider
import java.util.EnumSet

/**
 * A symbol the picker offers, with its label. An ORBAT unit also has its own mark uid, so placing it again moves it,
 * and its ORBAT id.
 */
internal data class Favourite(
    val symbol: MilSymbol,
    val label: String,
    val uid: String? = null,
    val unit: String? = null,
)

/** What tapping the marker opens: the favourites as tiles, and a search over every point symbol ATAK knows. */
internal class SymbolPicker(
    private val context: Context,
    private val look: Look,
) {
    fun show(
        favourites: List<Favourite>,
        identity: Identity,
        onPick: (Favourite) -> Unit,
    ) {
        val results = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val searchBox =
            look.field(context.getString(R.string.search_symbols)).apply {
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
                    look.tile(option.symbol.sidc, option.label, TILE_DP) {
                        sheet.dismiss()
                        onPick(option)
                    }
                }
            results.addView(look.grid(tiles, COLUMNS))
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
        sheet = look.sheet(body, WIDTH_DP)
        fill(favourites)
    }

    /** Types under headings in one sheet, so each is a single tap: no search, the list is short. */
    fun showGroups(
        groups: List<Pair<String, List<Favourite>>>,
        onPick: (Favourite) -> Unit,
    ) {
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        lateinit var sheet: Dialog
        groups.forEach { (heading, options) ->
            body.addView(look.caption(heading.uppercase()), look.rowParams())
            val tiles =
                options.map { option ->
                    look.tile(option.symbol.sidc, option.label, TILE_DP) {
                        sheet.dismiss()
                        onPick(option)
                    }
                }
            body.addView(look.grid(tiles, COLUMNS))
        }
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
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
        const val TILE_DP = 40
        const val COLUMNS = 4
        const val MAX_RESULTS = 24
        const val PLAIN_UNIT = "10031000000000000000" // any APP-6D code finds the APP-6D provider
    }
}
