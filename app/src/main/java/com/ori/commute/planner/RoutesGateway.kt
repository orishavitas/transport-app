package com.ori.commute.planner

import com.ori.commute.data.model.LegType
import com.ori.commute.data.model.Place
import java.time.Duration
import java.time.Instant

/**
 * The planner's only view of Google. Implemented by RoutesClient (Phase 3) and by
 * FakeRoutesGateway in tests. No Android types allowed here.
 */
interface RoutesGateway {
    /** Traffic-aware drive through [stops] in order. Returns one duration per hop (stops.size - 1). */
    suspend fun drive(stops: List<Place>, departure: Instant): List<Duration>

    /** Transit alternatives from [from] to [to] leaving at or after [departure]. */
    suspend fun transit(from: Place, to: Place, mode: LegType, departure: Instant): List<TransitOption>
}

/** One Google transit alternative, door to door between the two places (walking included). */
data class TransitOption(
    /** When to leave the origin place (first walking step included). */
    val departure: Instant,
    /** When the destination place is reached (last walking step included). */
    val arrival: Instant,
    /** Only the steps with travelMode == TRANSIT, in order. */
    val steps: List<TransitStep>,
    /** Total walking inside this alternative. */
    val walkMinutes: Int = 0,
)

data class TransitStep(
    val vehicleType: String,          // transitLine.vehicle.type, e.g. "HEAVY_RAIL", "BUS"
    val lineName: String?,            // transitLine.name
    val lineShortName: String?,       // transitLine.nameShort, e.g. "125"
    val departureStop: String?,
    val arrivalStop: String?,
    val departure: Instant,
    val arrival: Instant,
    val headsign: String? = null,
)

/** docs/03-tech-specs.md#routes-api: reject alternatives whose vehicles don't match the leg. */
object VehicleTypes {
    val RAIL = setOf("HEAVY_RAIL", "COMMUTER_TRAIN", "RAIL", "HIGH_SPEED_TRAIN", "LONG_DISTANCE_TRAIN")
    val BUS = setOf("BUS", "INTERCITY_BUS", "TROLLEYBUS")

    fun matches(option: TransitOption, mode: LegType): Boolean {
        if (option.steps.isEmpty()) return false
        return when (mode) {
            LegType.TRAIN -> option.steps.all { it.vehicleType in RAIL }
            LegType.BUS -> option.steps.all { it.vehicleType in BUS }
            LegType.TRANSIT_ANY -> true
            else -> false
        }
    }
}
