package com.ori.commute.planner

import com.ori.commute.data.model.LegType
import com.ori.commute.data.model.Place
import java.time.Duration
import java.time.Instant

/**
 * Deterministic stand-in for Google. Transit behaves like the real API in the ways the planner
 * relies on: it returns up to [maxAlternatives] options departing at or after the requested time,
 * within [horizon] of it, in departure order, and doesn't filter by vehicle type.
 */
class FakeRoutesGateway : RoutesGateway {
    /** Minutes for one hop, given the hop's start place, end place and the request's departure. */
    var driveMinutes: (from: Place, to: Place, departure: Instant) -> Long = { _, _, _ -> 10 }
    var maxAlternatives = 3
    var horizon: Duration = Duration.ofHours(3)

    private val timetable = mutableMapOf<Triple<String, String, LegType>, MutableList<TransitOption>>()

    val driveCalls = mutableListOf<Pair<List<String>, Instant>>()
    val transitCalls = mutableListOf<Pair<String, Instant>>()
    val totalCalls get() = driveCalls.size + transitCalls.size

    fun addTransit(from: Place, to: Place, mode: LegType, vararg options: TransitOption) {
        timetable.getOrPut(Triple(from.id, to.id, mode)) { mutableListOf() } += options
    }

    override suspend fun drive(stops: List<Place>, departure: Instant): List<Duration> {
        driveCalls += stops.map { it.name } to departure
        return stops.zipWithNext { a, b -> Duration.ofMinutes(driveMinutes(a, b, departure)) }
    }

    override suspend fun transit(from: Place, to: Place, mode: LegType, departure: Instant): List<TransitOption> {
        transitCalls += "${from.name}->${to.name} $mode" to departure
        return timetable[Triple(from.id, to.id, mode)].orEmpty()
            .filter { it.departure >= departure && it.departure <= departure + horizon }
            .sortedBy { it.departure }
            .take(maxAlternatives)
    }
}
