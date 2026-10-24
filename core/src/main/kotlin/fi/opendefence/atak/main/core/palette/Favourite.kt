package fi.opendefence.atak.main.core.palette

import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.UnitType

/**
 * A symbol the picker offers, with its label. An ORBAT unit also has its own mark uid, so placing it again moves it,
 * and its ORBAT id; one of ODMain's unit types has its [type].
 */
data class Favourite(
    val symbol: MilSymbol,
    val label: String,
    val uid: String? = null,
    val unit: String? = null,
    val type: UnitType? = null,
)
