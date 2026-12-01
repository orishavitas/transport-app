package com.ori.commute.planner

import com.ori.commute.data.model.LegType
import com.ori.commute.data.model.Route

/** FR-2.2: each leg starts where the previous one ended. BUFFER legs don't change location. */
object RouteValidator {

    data class ChainError(val legIndex: Int, val message: String)

    fun validate(route: Route, knownPlaceIds: Set<String>): List<ChainError> {
        if (route.legs.none { it.type != LegType.BUFFER }) {
            return listOf(ChainError(0, "Add at least one leg that goes somewhere."))
        }
        val errors = mutableListOf<ChainError>()
        var location: String? = null
        route.legs.forEachIndexed { i, leg ->
            if (leg.type == LegType.BUFFER) {
                if (leg.minutes < 0) errors += ChainError(i, "Minutes can't be negative.")
                return@forEachIndexed
            }
            val from = leg.fromPlaceId
            val to = leg.toPlaceId
            when {
                from == null || to == null -> errors += ChainError(i, "Pick a start and an end place.")
                from !in knownPlaceIds || to !in knownPlaceIds -> errors += ChainError(i, "This place was deleted. Pick another.")
                from == to -> errors += ChainError(i, "Start and end are the same place.")
                location != null && from != location -> errors += ChainError(i, "This leg must start where the previous one ended.")
            }
            location = to ?: location
        }
        return errors
    }
}
