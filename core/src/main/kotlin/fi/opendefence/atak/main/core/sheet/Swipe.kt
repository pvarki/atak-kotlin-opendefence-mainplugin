package fi.opendefence.atak.main.core.sheet

private const val SWIPE_MIN_DP = 96f // a pull that closes, at the least
private const val SWIPE_SHARE = 0.25f // of a tall sheet's height
private const val FLICK_MIN_DP = 24f // before a flick's speed counts
private const val FLICK_DP_S = 1000f

/**
 * Whether a sheet let go after a pull down of [travelDp] closes: a pull of at least 96 dp and a quarter of its height
 * [cardDp], or a downward flick of at least 1000 dp/s ([velocityDpS]) after at least 24 dp. Anything else springs back.
 */
fun swipeDismisses(
    travelDp: Float,
    cardDp: Float,
    velocityDpS: Float,
): Boolean {
    val pulled = travelDp >= SWIPE_MIN_DP && travelDp >= cardDp * SWIPE_SHARE
    val flicked = velocityDpS >= FLICK_DP_S && travelDp >= FLICK_MIN_DP
    return pulled || flicked
}
