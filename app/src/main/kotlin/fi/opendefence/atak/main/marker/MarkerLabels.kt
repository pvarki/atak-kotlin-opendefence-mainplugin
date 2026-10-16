package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.HqTfDummy
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status

/** What the popup calls things, in the user's language, and the colours it shows them in. */
internal class MarkerLabels(
    private val context: Context,
) {
    /** What the size button offers, in order. APP-6D has no echelon for one person: an individual has no size mark. */
    val sizes: List<Echelon> = SIZES.map { it.first }

    fun size(echelon: Echelon): String {
        val name = if (echelon == Echelon.SECTION) R.string.echelon_section else SIZES.first { it.first == echelon }.second
        return "${context.getString(name)} ${glyph(echelon)}".trim()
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

    fun identity(identity: Identity): String =
        context.getString(
            when (identity) {
                Identity.UNKNOWN -> R.string.affiliation_unknown
                Identity.HOSTILE -> R.string.affiliation_enemy
                Identity.FRIEND, Identity.NEUTRAL -> R.string.friendly
            },
        )

    /** APP-6 frame fills: unknown yellow, hostile red. */
    fun colour(identity: Identity): Int = if (identity == Identity.UNKNOWN) Color.rgb(0xFF, 0xFF, 0x80) else Color.rgb(0xFF, 0x80, 0x80)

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

    private companion object {
        val SIZES =
            listOf(
                Echelon.NONE to R.string.echelon_individual,
                Echelon.TEAM to R.string.echelon_team,
                Echelon.SQUAD to R.string.echelon_squad,
                Echelon.PLATOON to R.string.echelon_platoon,
                Echelon.COMPANY to R.string.echelon_company,
                Echelon.BATTALION to R.string.echelon_battalion,
                Echelon.REGIMENT to R.string.echelon_regiment,
                Echelon.BRIGADE to R.string.echelon_brigade,
            )

        fun glyph(echelon: Echelon): String =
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
    }
}
