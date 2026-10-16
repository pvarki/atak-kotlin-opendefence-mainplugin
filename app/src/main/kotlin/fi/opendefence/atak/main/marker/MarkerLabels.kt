package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.HqTfDummy
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Position
import fi.opendefence.atak.main.core.symbol.PositionGroup
import fi.opendefence.atak.main.core.symbol.Status

/** What the popup calls things, in the user's language, and the colours it shows them in. */
internal class MarkerLabels(
    private val context: Context,
) {
    /** What the size choice offers, smallest first. APP-6D has no mark for one person: an individual has none. */
    val sizes: List<Echelon> =
        listOf(
            Echelon.NONE,
            Echelon.TEAM,
            Echelon.SQUAD,
            Echelon.PLATOON,
            Echelon.COMPANY,
            Echelon.BATTALION,
            Echelon.REGIMENT,
            Echelon.BRIGADE,
        )

    /** The APP-6D size mark, e.g. •••, as drawn above the frame; empty for none. */
    fun size(echelon: Echelon): String =
        when (echelon) {
            Echelon.NONE -> ""
            Echelon.TEAM -> "Ø"
            Echelon.SQUAD -> "•"
            Echelon.SECTION -> "••"
            Echelon.PLATOON -> "•••"
            Echelon.COMPANY -> "I"
            Echelon.BATTALION -> "II"
            Echelon.REGIMENT -> "III"
            Echelon.BRIGADE -> "X"
        }

    fun status(status: Status): String =
        context.getString(
            when (status) {
                Status.ANTICIPATED -> R.string.status_anticipated
                Status.PRESENT -> R.string.status_present
                Status.DESTROYED -> R.string.status_destroyed
            },
        )

    fun indicator(indicator: HqTfDummy): String =
        context.getString(
            when (indicator) {
                HqTfDummy.HEADQUARTERS -> R.string.indicator_hq
                HqTfDummy.TASK_FORCE -> R.string.indicator_task_force
                HqTfDummy.FEINT_DUMMY -> R.string.indicator_dummy
            },
        )

    /** The short form a modifiers cell shows, e.g. HQ. */
    fun indicatorShort(indicator: HqTfDummy): String =
        context.getString(
            when (indicator) {
                HqTfDummy.HEADQUARTERS -> R.string.indicator_hq_short
                HqTfDummy.TASK_FORCE -> R.string.indicator_task_force_short
                HqTfDummy.FEINT_DUMMY -> R.string.indicator_dummy_short
            },
        )

    fun position(position: Position): String =
        context.getString(
            when (position) {
                Position.FIGHTING_POSITION -> R.string.position_fighting
                Position.ALTERNATE_POSITION -> R.string.position_alternate
                Position.SUPPLEMENTARY_POSITION -> R.string.position_supplementary
                Position.GATHERING_POINT -> R.string.position_gathering
                Position.OBSERVATION_POST -> R.string.position_op
                Position.LISTENING_POST -> R.string.position_lp
                Position.FORWARD_OBSERVER -> R.string.position_fo
                Position.FIRING_POSITION -> R.string.position_firing
                Position.ANTI_TANK_POSITION -> R.string.position_antitank
                Position.COVER_POINT -> R.string.position_cover
                Position.CHECKPOINT -> R.string.position_checkpoint
                Position.MEETING_POINT -> R.string.position_meeting
                Position.GUARD_POST -> R.string.position_sentry
                Position.PATROL_LINE -> R.string.position_patrol
                Position.RESERVE_MINEFIELD -> R.string.position_minefield
                Position.BASE -> R.string.position_support
                Position.SATCOM -> R.string.position_satcom
                Position.CELLULAR -> R.string.position_cellular
                Position.COPPER_LINE -> R.string.position_copper
                Position.FIBRE_LINE -> R.string.position_fibre
            },
        )

    fun group(group: PositionGroup): String =
        context.getString(
            when (group) {
                PositionGroup.POSITIONS -> R.string.group_positions
                PositionGroup.POSTS -> R.string.group_posts
                PositionGroup.FIRES -> R.string.group_fires
                PositionGroup.GUARDING -> R.string.group_guarding
                PositionGroup.OBSTACLES -> R.string.group_obstacles
                PositionGroup.SIGNALS -> R.string.group_signals
            },
        )

    fun recent(): String = context.getString(R.string.group_recent)

    fun identity(identity: Identity): String =
        context.getString(
            when (identity) {
                Identity.UNKNOWN -> R.string.affiliation_unknown
                Identity.HOSTILE -> R.string.affiliation_enemy
                Identity.NEUTRAL -> R.string.affiliation_neutral
                Identity.FRIEND -> R.string.friendly
            },
        )

    /** The APP-6 frame fill of each identity. */
    fun colour(identity: Identity): Int =
        when (identity) {
            Identity.UNKNOWN -> Color.rgb(0xFF, 0xFF, 0x80)
            Identity.NEUTRAL -> Color.rgb(0xAA, 0xFF, 0xAA)
            Identity.FRIEND -> Color.rgb(0x80, 0xE0, 0xFF)
            Identity.HOSTILE -> Color.rgb(0xFF, 0x80, 0x80)
        }

    /** A model name as it is, e.g. `T-72`; a kind of vehicle or person in the user's language. */
    fun equipment(equipment: Equipment): String =
        when (equipment) {
            Equipment.GENERAL -> context.getString(R.string.equipment_general)
            Equipment.PERSON -> context.getString(R.string.equipment_person)
            Equipment.CAR_SEDAN -> context.getString(R.string.equipment_car_sedan)
            Equipment.CAR_ESTATE -> context.getString(R.string.equipment_car_estate)
            Equipment.CAR_SMALL -> context.getString(R.string.equipment_car_small)
            Equipment.CAR_SUV -> context.getString(R.string.equipment_car_suv)
            Equipment.CAR_MILITARY -> context.getString(R.string.equipment_car_military)
            Equipment.TRUCK -> context.getString(R.string.equipment_truck)
            else -> equipment.type.orEmpty()
        }
}
