package fi.opendefence.atak.main.admin

import android.app.Dialog
import android.content.Context
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.config.Setup
import fi.opendefence.atak.main.core.item.isMarkName
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.marker.Favourite
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MarkerLabels
import fi.opendefence.atak.main.marker.SymbolPicker

/**
 * The server's favourites, per affiliation: the types a popup offers first. Add a type by search, rename it, move it
 * up, take it out. Each change is one Undo step in the admin's draft ([AdminDraft]).
 */
internal class FavouritesEditor(
    private val context: Context,
    private val look: Look,
    private val drafts: AdminDraft,
) {
    private val labels = MarkerLabels(context)
    private var identity = Identity.HOSTILE
    private var sheet: Dialog? = null

    fun show() {
        sheet?.dismiss()
        val palette = drafts.draft.setup.favourites(identity)
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(look.caption(context.getString(R.string.menu_favourites).uppercase()))
        val sides = IDENTITIES.map { labels.identity(it) to labels.colour(it) }
        body.addView(look.segmented(sides, IDENTITIES.indexOf(identity)) { switch(IDENTITIES[it]) }, look.rowParams())
        palette.entries.forEachIndexed { index, entry ->
            body.addView(look.row(entry.symbol.sidc, entry.label, false, { actions(palette, index) }, null), look.rowParams())
        }
        val buttons =
            listOf(
                look.chip(context.getString(R.string.done), { sheet?.dismiss() }, Look.Kind.QUIET),
                look.chip(context.getString(R.string.favourites_add), { add(palette) }, Look.Kind.STRONG),
            )
        body.addView(look.grid(buttons, 2), look.rowParams())
        sheet = look.sheet(ScrollView(context).apply { addView(body) }, WIDTH_DP)
    }

    private fun switch(next: Identity) {
        identity = next
        show()
    }

    // A type from the search; its name is the symbol table's, shortened to fit a button, and the admin can rename it.
    // A name the favourites could not read back gives way to the affiliation's.
    private fun add(palette: Palette) {
        if (palette.entries.size >= Palette.MAX_ENTRIES) return toast(R.string.favourites_full)
        SymbolPicker(context, look).show(emptyList(), identity) { picked ->
            val label =
                picked.label
                    .filter { it != '|' && !Character.isISOControl(it) }
                    .take(LABEL_MAX)
                    .trim()
            save(
                palette,
                Palette(palette.entries + PaletteEntry(picked.symbol.type, label.takeIf(::isMarkName) ?: labels.identity(identity))),
            )
        }
    }

    private fun actions(
        palette: Palette,
        index: Int,
    ) {
        val entry = palette.entries[index]
        lateinit var menu: Dialog
        val close = { action: () -> Unit ->
            {
                menu.dismiss()
                action()
            }
        }
        val others = palette.entries.toMutableList()
        val cells =
            listOfNotNull(
                look.chip(context.getString(R.string.orbat_rename), close { rename(palette, index) }),
                if (index > 0) {
                    look.chip(
                        context.getString(R.string.favourites_up),
                        close {
                            others.add(index - 1, others.removeAt(index))
                            save(palette, Palette(others))
                        },
                    )
                } else {
                    null
                },
                // The last one stays: none at all reads back as the built-in favourites.
                if (palette.entries.size > 1) {
                    look.chip(
                        context.getString(R.string.favourites_remove),
                        close {
                            others.removeAt(index)
                            save(palette, Palette(others))
                        },
                    )
                } else {
                    null
                },
                look.chip(context.getString(R.string.cancel), { menu.dismiss() }, Look.Kind.QUIET),
            )
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(look.row(entry.symbol.sidc, entry.label, false, {}, null))
                addView(look.grid(cells, 2), look.rowParams())
            }
        menu = look.sheet(body, WIDTH_DP)
    }

    private fun rename(
        palette: Palette,
        index: Int,
    ) = look.ask(context.getString(R.string.orbat_rename), palette.entries[index].label) { text ->
        val ok = isMarkName(text) // as the favourites are read back
        if (ok) {
            save(
                palette,
                Palette(
                    palette.entries.mapIndexed { i, e ->
                        if (i ==
                            index
                        ) {
                            e.copy(label = text)
                        } else {
                            e
                        }
                    },
                ),
            )
        } else {
            toast(R.string.bad_name)
        }
        ok
    }

    // [next] in place of [shown] in the draft, unless an import or a publish changed the favourites meanwhile: then the
    // editor shows those and says so, instead of overwriting them. The built-in favourites are kept as none.
    private fun save(
        shown: Palette,
        next: Palette,
    ) {
        val setup = drafts.draft.setup
        val kept = next.takeIf { it.entries != Palette.builtIn(identity).entries } ?: Palette(emptyList())
        when {
            setup.favourites(identity).entries != shown.entries -> toast(R.string.config_changed)
            !drafts.change(Setup(setup.orbat, setup.palettes + (identity to kept), null)) -> toast(R.string.builder_not_saved)
        }
        show()
    }

    private fun toast(text: Int) = Toast.makeText(MapView.getMapView().context, context.getString(text), Toast.LENGTH_SHORT).show()

    private companion object {
        val IDENTITIES = listOf(Identity.NEUTRAL, Identity.UNKNOWN, Identity.HOSTILE, Identity.FRIEND)
        const val LABEL_MAX = 24
        const val WIDTH_DP = 380
    }
}
