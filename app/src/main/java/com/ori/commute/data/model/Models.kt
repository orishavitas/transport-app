package com.ori.commute.data.model

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Instant

// Data models from docs/03-tech-specs.md#data-models.
// Pure Kotlin + kotlinx.serialization only: no Android imports (the planner is unit tested on the JVM).

@Serializable
data class Place(
    val id: String,            // UUID
    val name: String,          // "Home", "Kid's school"
    val placeId: String,       // Google Place ID
    val address: String,
    val lat: Double,
    val lng: Double,
)

@Serializable
enum class LegType { DRIVE, TRAIN, BUS, TRANSIT_ANY, BUFFER }

val LegType.isScheduled: Boolean
    get() = this == LegType.TRAIN || this == LegType.BUS || this == LegType.TRANSIT_ANY

@Serializable
data class Leg(
    val id: String,
    val type: LegType,
    val fromPlaceId: String? = null,   // our Place.id; null for BUFFER
    val toPlaceId: String? = null,
    val minutes: Int = 0,              // BUFFER only
    val label: String = "",            // BUFFER label, e.g. "Drop off"
)

@Serializable
data class ActiveWindow(
    val days: Set<@Serializable(with = DayOfWeekSerializer::class) DayOfWeek> = WORK_WEEK,
    val startMinute: Int,              // minutes after midnight
    val endMinute: Int,
) {
    companion object {
        val WORK_WEEK: Set<DayOfWeek> = setOf(
            DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY,
        )
    }
}

@Serializable
data class Route(
    val id: String,                    // "work" | "home"
    val name: String,
    val legs: List<Leg>,
    val window: ActiveWindow,
)

@Serializable
data class Settings(
    val languageCode: String = "he",   // station/line names in Hebrew; "en" optional
    val dailyRequestCap: Int = 250,
    val refreshMinutes: Int = 15,
)

// ---- Output ----

@Serializable
data class PlannedLeg(
    val legId: String,
    val type: LegType,
    @Serializable(with = InstantSerializer::class) val start: Instant,
    @Serializable(with = InstantSerializer::class) val end: Instant,
    val title: String,                 // "Drive to Kid's school", "Train 07:46"
    val lineName: String? = null,      // "125", "Israel Railways"
    val fromStop: String? = null,
    val toStop: String? = null,
    val headsign: String? = null,
    val waitBeforeMinutes: Int = 0,
    val walkMinutes: Int = 0,          // walking inside a transit leg (shown when > 0)
)

@Serializable
data class Plan(
    val routeId: String,
    @Serializable(with = InstantSerializer::class) val leave: Instant,
    @Serializable(with = InstantSerializer::class) val arrive: Instant,
    val legs: List<PlannedLeg>,
    @Serializable(with = InstantSerializer::class) val computedAt: Instant,
)

/** What the widget reads. */
@Serializable
data class PlanSnapshot(
    val routeId: String,
    val plans: List<Plan>,
    @Serializable(with = InstantSerializer::class) val computedAt: Instant,
    val status: Status,
    val message: String? = null,
)

@Serializable
enum class Status { OK, STALE, OFFLINE, NO_SERVICE, ERROR, NO_KEY }
