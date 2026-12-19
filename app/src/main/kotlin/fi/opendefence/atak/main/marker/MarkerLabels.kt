package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.item.Activity
import fi.opendefence.atak.main.core.palette.Favourite
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.Graphic
import fi.opendefence.atak.main.core.symbol.GraphicGroup
import fi.opendefence.atak.main.core.symbol.HqTfDummy
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Modifier
import fi.opendefence.atak.main.core.symbol.SectorModifier
import fi.opendefence.atak.main.core.symbol.Status

/** What the popup calls things, in the user's language, and the colours it shows them in. */
internal class MarkerLabels(
    private val context: Context,
) {
    /**
     * What the size choice offers, smallest first: every size, as Finnish military symbols (the SML) draw them, a
     * partio (patrol) one dot and a ryhmä (squad) two. APP-6D has no mark for one person: an individual has none.
     */
    val sizes: List<Echelon> = Echelon.entries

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

    /** What a size is called, the Finnish way: one dot is a patrol (partio), two a squad (ryhmä). */
    fun sizeName(echelon: Echelon): String =
        context.getString(
            when (echelon) {
                Echelon.NONE -> R.string.size_none
                Echelon.TEAM -> R.string.size_crew
                Echelon.SQUAD -> R.string.size_patrol
                Echelon.SECTION -> R.string.size_squad
                Echelon.PLATOON -> R.string.size_platoon
                Echelon.COMPANY -> R.string.size_company
                Echelon.BATTALION -> R.string.size_battalion
                Echelon.REGIMENT -> R.string.size_regiment
                Echelon.BRIGADE -> R.string.size_brigade
            },
        )

    fun activity(activity: Activity): String =
        context.getString(
            when (activity) {
                Activity.MOVING -> R.string.activity_moving
                Activity.STATIONARY -> R.string.activity_halted
                Activity.DIGGING_IN -> R.string.activity_digging
                Activity.FIRING -> R.string.activity_firing
            },
        )

    fun status(status: Status): String =
        context.getString(
            when (status) {
                Status.ANTICIPATED -> R.string.status_anticipated
                Status.PRESENT -> R.string.status_present
                Status.DESTROYED -> R.string.status_destroyed
            },
        )

    /** A modifier as the Modifiers sheet names it, e.g. Headquarters or Tracked. */
    fun modifier(modifier: Modifier): String = context.getString(names(modifier).first)

    /** The short form a modifiers cell shows, e.g. HQ. */
    fun modifierShort(modifier: Modifier): String = context.getString(names(modifier).second)

    // A modifier's full and short names: a land unit's and a vehicle's Tracked are one word.
    private fun names(modifier: Modifier): Pair<Int, Int> =
        when (modifier) {
            HqTfDummy.HEADQUARTERS -> R.string.indicator_hq to R.string.indicator_hq_short
            HqTfDummy.TASK_FORCE -> R.string.indicator_task_force to R.string.indicator_task_force_short
            HqTfDummy.FEINT_DUMMY -> R.string.indicator_dummy to R.string.indicator_dummy_short
            SectorModifier.ARMOURED, SectorModifier.ARMOURED_VEHICLE -> R.string.modifier_armoured to R.string.modifier_armoured_short
            SectorModifier.WHEELED, SectorModifier.WHEELED_VEHICLE -> R.string.modifier_wheeled to R.string.modifier_wheeled_short
            SectorModifier.TRACKED, SectorModifier.TRACKED_VEHICLE -> R.string.modifier_tracked to R.string.modifier_tracked_short
            SectorModifier.AIRBORNE -> R.string.modifier_airborne to R.string.modifier_airborne_short
            SectorModifier.SNIPER -> R.string.modifier_sniper to R.string.modifier_sniper_short
            SectorModifier.SKI -> R.string.modifier_ski to R.string.modifier_ski_short
            SectorModifier.RIOT_CONTROL -> R.string.modifier_riot to R.string.modifier_riot_short
            SectorModifier.DOG -> R.string.modifier_dog to R.string.modifier_dog_short
            SectorModifier.REFUGEES -> R.string.modifier_refugees to R.string.modifier_refugees_short
            SectorModifier.AID_ORGANISATION -> R.string.modifier_aid to R.string.modifier_aid_short
            SectorModifier.LEADER -> R.string.modifier_leader to R.string.modifier_leader_short
            SectorModifier.RECONNAISSANCE -> R.string.modifier_recon to R.string.modifier_recon_short
            SectorModifier.ATTACK -> R.string.modifier_attack to R.string.modifier_attack_short
            SectorModifier.BOMBER -> R.string.modifier_bomber to R.string.modifier_bomber_short
            SectorModifier.CARGO -> R.string.modifier_cargo to R.string.modifier_cargo_short
            SectorModifier.JAMMER -> R.string.modifier_jammer to R.string.modifier_jammer_short
            SectorModifier.COMMUNICATIONS -> R.string.modifier_relay to R.string.modifier_relay_short
            SectorModifier.CLOSE_RANGE -> R.string.modifier_close_range to R.string.modifier_close_range_short
            SectorModifier.SHORT_RANGE -> R.string.modifier_short_range to R.string.modifier_short_range_short
            SectorModifier.MEDIUM_RANGE -> R.string.modifier_medium_range to R.string.modifier_medium_range_short
            SectorModifier.LONG_RANGE -> R.string.modifier_long_range to R.string.modifier_long_range_short
        }

    /** A count as the size pill shows it, e.g. ×3, where an echelon's mark would be; empty for none. */
    fun count(count: Int?): String = count?.let { "$TIMES$it" }.orEmpty()

    /** A favourite as the user sees it: a built-in one in the user's language. Data keeps its English label. */
    fun favourite(entry: PaletteEntry): String = Palette.label(entry, context.resources.getBoolean(R.bool.labels_in_finnish))

    /** [favourite] for the picker and the popup: an ORBAT unit, a unit type or a mark being edited shows its own label. */
    fun favourite(favourite: Favourite): String =
        if (favourite.unit != null || favourite.type != null || favourite.uid != null) {
            favourite.label
        } else {
            favourite(PaletteEntry(favourite.symbol, favourite.label))
        }

    fun graphic(graphic: Graphic): String =
        context.getString(
            when (graphic) {
                Graphic.FIGHTING_POSITION -> R.string.position_fighting
                Graphic.ALTERNATE_POSITION -> R.string.position_alternate
                Graphic.SUPPLEMENTARY_POSITION -> R.string.position_supplementary
                Graphic.GATHERING_POINT -> R.string.position_gathering
                Graphic.OBSERVATION_POST -> R.string.position_op
                Graphic.LISTENING_POST -> R.string.position_lp
                Graphic.FORWARD_OBSERVER -> R.string.position_fo
                Graphic.FIRING_POSITION -> R.string.position_firing
                Graphic.ANTI_TANK_POSITION -> R.string.position_antitank
                Graphic.COVER_POINT -> R.string.position_cover
                Graphic.CHECKPOINT -> R.string.position_checkpoint
                Graphic.MEETING_POINT -> R.string.position_meeting
                Graphic.GUARD_POST -> R.string.position_sentry
                Graphic.PATROL_LINE -> R.string.position_patrol
                Graphic.RESERVE_MINEFIELD -> R.string.position_minefield
                Graphic.BASE -> R.string.position_support
                Graphic.SATCOM -> R.string.position_satcom
                Graphic.CELLULAR -> R.string.position_cellular
                Graphic.COPPER_LINE -> R.string.position_copper
                Graphic.FIBRE_LINE -> R.string.position_fibre
                Graphic.ROUTE -> R.string.route_route
                Graphic.AXIS_OF_ADVANCE -> R.string.route_axis
                Graphic.DIRECTION_OF_ATTACK -> R.string.route_attack
                Graphic.SUPPLY_ROUTE -> R.string.route_supply
                Graphic.START_THRESHOLD -> R.string.route_start
                Graphic.ARRIVAL_THRESHOLD -> R.string.route_arrival
                Graphic.HALT_AREA -> R.string.route_halt
                Graphic.REST_AREA -> R.string.route_rest
                Graphic.ASSEMBLY_AREA -> R.string.route_assembly
                Graphic.AREA_OF_OPERATIONS -> R.string.area_operations
                Graphic.NAMED_AREA -> R.string.area_interest
                Graphic.OBJECTIVE -> R.string.area_objective
                Graphic.BATTLE_POSITION -> R.string.area_battle
                Graphic.STRONG_POINT -> R.string.area_strong
                Graphic.ENGAGEMENT_AREA -> R.string.area_engagement
                Graphic.SUPPORT_BY_FIRE -> R.string.area_support_fire
                Graphic.BOUNDARY -> R.string.line_boundary
                Graphic.PHASE_LINE -> R.string.line_phase
                Graphic.LINE_OF_DEPARTURE -> R.string.line_departure
                Graphic.LIMIT_OF_ADVANCE -> R.string.line_limit
            },
        )

    fun group(group: GraphicGroup): String =
        context.getString(
            when (group) {
                GraphicGroup.POSITIONS -> R.string.group_positions
                GraphicGroup.POSTS -> R.string.group_posts
                GraphicGroup.FIRES -> R.string.group_fires
                GraphicGroup.GUARDING -> R.string.group_guarding
                GraphicGroup.OBSTACLES -> R.string.group_obstacles
                GraphicGroup.SIGNALS -> R.string.group_signals
                GraphicGroup.MOVEMENT -> R.string.group_movement
                GraphicGroup.MARCH -> R.string.group_march
                GraphicGroup.COMMAND -> R.string.group_command
                GraphicGroup.MANOEUVRE -> R.string.group_manoeuvre
                GraphicGroup.LINES -> R.string.group_lines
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

    /** The APP-6 frame of each identity, a drawable outlined in white for [Look.segmented] to tint. */
    fun frame(identity: Identity): Int =
        when (identity) {
            Identity.UNKNOWN -> R.drawable.frame_unknown
            Identity.NEUTRAL -> R.drawable.frame_neutral
            Identity.FRIEND -> R.drawable.frame_friend
            Identity.HOSTILE -> R.drawable.frame_hostile
        }

    /**
     * The colour a line or an area of [identity] is drawn in, strong enough to read on a map: null for a friendly one,
     * which ODMain draws in its friendly blue.
     */
    fun lineColour(identity: Identity): Int? =
        when (identity) {
            Identity.FRIEND -> null
            Identity.HOSTILE -> Color.rgb(0xFF, 0x3B, 0x30)
            Identity.UNKNOWN -> Color.rgb(0xFF, 0xCC, 0x00)
            Identity.NEUTRAL -> Color.rgb(0x34, 0xC7, 0x59)
        }

    /** A model name as it is, e.g. `T-72`; a kind of vehicle, drone or person in the user's language. */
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
            Equipment.AMBULANCE -> context.getString(R.string.equipment_ambulance)
            Equipment.FIRE_ENGINE -> context.getString(R.string.equipment_fire_engine)
            Equipment.POLICE_CAR -> context.getString(R.string.equipment_police_car)
            Equipment.VAN_BUS -> context.getString(R.string.equipment_van_bus)
            Equipment.MULTIROTOR -> context.getString(R.string.equipment_multirotor)
            Equipment.FIXED_WING_ELECTRIC -> context.getString(R.string.equipment_fixed_wing_electric)
            Equipment.FIXED_WING_COMBUSTION -> context.getString(R.string.equipment_fixed_wing_combustion)
            Equipment.UA_MULTIROTOR -> context.getString(R.string.equipment_multirotor)
            Equipment.UA_VTOL_WING -> context.getString(R.string.equipment_vtol_wing)
            Equipment.UA_WING_ELECTRIC -> context.getString(R.string.equipment_fixed_wing_electric)
            Equipment.UA_WING_COMBUSTION -> context.getString(R.string.equipment_fixed_wing_combustion)
            else -> equipment.type.orEmpty()
        }

    private companion object {
        const val TIMES = "×"
    }
}
