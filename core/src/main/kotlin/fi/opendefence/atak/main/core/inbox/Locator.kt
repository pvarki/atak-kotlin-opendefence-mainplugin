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

/** A box on a [Locator], in pixels from its top-left corner. */
data class PxBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    /** Whether it and [other] overlap, or come closer than [gap]. */
    fun meets(
        other: PxBox,
        gap: Float = 0f,
    ): Boolean = left < other.right + gap && other.left < right + gap && top < other.bottom + gap && other.top < bottom + gap

    /** Whether it reaches into the circle of [radius] about [centre]. */
    fun meets(
        centre: Px,
        radius: Float,
    ): Boolean {
        val dx = centre.x - centre.x.coerceIn(left, right)
        val dy = centre.y - centre.y.coerceIn(top, bottom)
        return dx * dx + dy * dy < radius * radius
    }
}

/** A ring's distance on a [Locator]: the ring at [ring] in [Locator.rings], its label's back from edge to edge [box]. */
data class RingLabel(
    val ring: Int,
    val box: PxBox,
)

/**
 * ODMain's own small picture of where an item is, north up, drawn by `:app` in a box of the size it was made for: at its
 * [centre] me, [fromMe], or without a fix the middle of the item's shape; range rings about the centre, [rings], the outer
 * one a margin in from the box's nearer edge, a round distance apart; the item's [points] at their true bearing and
 * distance, scaled so all lie inside the outer ring, an area when [closed]; and [anchor], where its symbol goes: the
 * point itself, else the middle of its shape. Only where it [shows] something to read. ATAK offers no picture of its
 * map for an area that a plugin may take without new reach into ATAK's process, so this is drawn instead. Memory only.
 */
data class Locator(
    val centre: Px,
    val fromMe: Boolean,
    val rings: List<Ring>,
    val points: List<Px>,
    val closed: Boolean,
    val anchor: Px,
) {
    /**
     * Where the rings' distances go, outer first ([RingLabel]): each label [widths] wide, by ring, and [height] high, its
     * back included, centred where one diagonal from the centre crosses its ring, inside the box. The outer ring's, then
     * inward each that clears the last one placed by [gap]; none meets the north mark's [north] box, my dot's halo,
     * [halo] about the centre where it is me ([fromMe]), or the item's symbol, [item] about [anchor] each way. The
     * diagonal is the one most away from the item whose outer ring's label has room, else the one with the most.
     */
    fun labels(
        widths: List<Float>,
        height: Float,
        north: PxBox,
        halo: Float,
        item: Float,
        gap: Float,
    ): List<RingLabel> {
        val dx = anchor.x - centre.x
        val dy = anchor.y - centre.y
        val tries = DIAGONALS.sortedBy { (x, y) -> x * dx + y * dy }.map { labels(it, widths, height, north, halo, item, gap) }
        return tries.firstOrNull { it.firstOrNull()?.ring == rings.lastIndex } ?: tries.maxBy { it.size }
    }

    // [labels] along the [diagonal], x and y each 1 or -1, y down.
    private fun labels(
        diagonal: Pair<Int, Int>,
        widths: List<Float>,
        height: Float,
        north: PxBox,
        halo: Float,
        item: Float,
        gap: Float,
    ): List<RingLabel> {
        val inside = PxBox(0f, 0f, 2 * centre.x, 2 * centre.y)
        val symbol = PxBox(anchor.x - item, anchor.y - item, anchor.x + item, anchor.y + item)
        val out = ArrayList<RingLabel>()
        for (i in rings.indices.reversed()) {
            val along = rings[i].radius * DIAGONAL
            val x = centre.x + diagonal.first * along
            val y = centre.y + diagonal.second * along
            val w = widths.getOrElse(i) { 0f } / 2
            val box = PxBox(x - w, y - height / 2, x + w, y + height / 2)
            val clear =
                box.left >= inside.left &&
                    box.top >= inside.top &&
                    box.right <= inside.right &&
                    box.bottom <= inside.bottom &&
                    !box.meets(north) &&
                    !(fromMe && box.meets(centre, halo)) &&
                    !(item > 0f && box.meets(symbol)) &&
                    out.lastOrNull()?.box?.meets(box, gap) != true
            if (clear) out.add(RingLabel(i, box))
        }
        return out
    }

    companion object {
        // The four diagonals, x and y each 1 or -1, y down: south-east first, north-west, where the north mark is, last.
        private val DIAGONALS = listOf(1 to 1, -1 to 1, 1 to -1, -1 to -1)
        private const val DIAGONAL = 0.70710677f // cos 45°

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
         * Whether a locator of the valid [shape] from [me] shows something to read: a line or an area always, its rings
         * giving its size; a lone point only from a fix it is not at, since rings about the point alone, or about me on
         * it, measure nothing.
         */
        fun shows(
            shape: Shape,
            me: Point?,
        ): Boolean {
            if (!shape.valid) return false
            if (shape.points.size > 1) return true
            val from = me?.takeIf { it.valid } ?: return false
            return bearing(from, shape) != null
        }

        /**
         * [shape]'s locator in a box [width] by [height] pixels, its outer ring [margin] in from the nearer edge, about
         * [me], else about the middle of the shape; null where it [shows] nothing.
         */
        fun of(
            shape: Shape,
            me: Point?,
            width: Float,
            height: Float,
            margin: Float,
        ): Locator? {
            if (!shows(shape, me)) return null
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
