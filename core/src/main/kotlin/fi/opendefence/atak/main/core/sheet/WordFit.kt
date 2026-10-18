package fi.opendefence.atak.main.core.sheet

/**
 * The text size at which a label's [widest] word, measured at [size], fits [room] whole: [size] itself when it fits,
 * else smaller in proportion, but never below [smallest]. A narrow tile then shows "Avustusjärjestö" in one piece
 * rather than break it in two.
 */
fun wordFitSize(
    size: Float,
    smallest: Float,
    widest: Float,
    room: Float,
): Float = if (widest <= room || room <= 0f) size else (size * room / widest).coerceIn(smallest, size)
