package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.fire.Plane
import fi.opendefence.atak.main.core.fire.Xy
import java.util.Locale

/** A spot on a [Locator], in pixels from its top-left corner. */
data class Px(
    val x: Float,
    val y: Float,
)

/** A range ring of a [Locator]: [radius] pixels about its centre, [metres] from it on the ground. */
data class Ring(
    val radius: Float,
    val metres: Double,
)

/**
 * ODMain's own small picture of where an item is, north up, drawn by `:app` in a box of the size it was made for: at its
 * [centre] me, [fromMe], or without a fix the middle of the item's shape; range rings about the centre, [rings], the outer
 * one a margin in from the box's nearer edge, a round distance apart; the item's [points] at their true bearing and
 * distance, scaled so all lie inside the outer ring, an area when [closed]; and [anchor], where its symbol goes: the
 * point itself, else the middle of its shape. ATAK offers no supported way to draw a picture of its map for an area,
 * so this is drawn instead. Memory only.
 */
data class Locator(
    val centre: Px,
    val fromMe: Boolean,
    val rings: List<Ring>,
    val points: List<Px>,
    val closed: Boolean,
    val anchor: Px,
) {
    companion object {
        /** The ring steps, metres: round distances, 1, 2 and 5 of each power of ten. */
        val STEPS: List<Double> =
            listOf(10.0, 100.0, 1_000.0, 10_000.0, 100_000.0, 1_000_000.0).flatMap { listOf(it, 2 * it, 5 * it) }

        /** How many rings at least and at most. */
        const val MIN_RINGS = 2
        const val MAX_RINGS = 4

        /** The outer ring reaches at least this much past the item's farthest point, so none lies on it. */
        const val REACH = 1.1

        private const val KM = 1_000.0

        /**
         * [shape]'s locator in a box [width] by [height] pixels, its outer ring [margin] in from the nearer edge, about
         * [me], else about the middle of the shape; null for a shape that is not valid.
         */
        fun of(
            shape: Shape,
            me: Point?,
            width: Float,
            height: Float,
            margin: Float,
        ): Locator? {
            if (!shape.valid) return null
            val from = me?.takeIf { it.valid }
            val middle = Whereabouts.centre(shape)
            val origin = from ?: middle
            val plane = Plane(origin.lat, origin.lon)
            val xy = shape.points.map { plane.xy(it.lat, it.lon) }
            val far = xy.maxOf { it.distanceTo(Xy(0.0, 0.0)) }
            val (step, count) = rings(far)
            val outer = maxOf(1f, minOf(width, height) / 2 - margin)
            val scale = outer / (step * count)
            val centre = Px(width / 2, height / 2)

            fun px(p: Xy) = Px((centre.x + p.x * scale).toFloat(), (centre.y - p.y * scale).toFloat())
            val points = xy.map(::px)
            val anchor = if (points.size == 1) points[0] else px(plane.xy(middle.lat, middle.lon))
            val rings = (1..count).map { Ring(outer * it / count, step * it) }
            return Locator(centre, from != null, rings, points, shape.area, anchor)
        }

        /**
         * The ring step, metres, and how many rings, for an item [far] metres from the centre: the tightest outer ring
         * that reaches [REACH] times past it, with fewer rings where two reach as far.
         */
        fun rings(far: Double): Pair<Double, Int> {
            val need = far * REACH
            return STEPS
                .flatMap { step -> (MIN_RINGS..MAX_RINGS).map { step to it } }
                .filter { (step, count) -> step * count >= need }
                .minWithOrNull(compareBy<Pair<Double, Int>>({ it.first * it.second }, { it.second }))
                ?: (STEPS.last() to MAX_RINGS)
        }

        /** A ring's distance as its label says it: "500 m", "2 km", "1.5 km" ("1,5 km" in Finnish, by [locale]). */
        fun label(
            metres: Double,
            locale: Locale,
        ): String =
            when {
                metres < KM -> "${metres.toLong()} m"
                metres % KM == 0.0 -> "${(metres / KM).toLong()} km"
                else -> Display.distance(metres, locale)
            }
    }
}
