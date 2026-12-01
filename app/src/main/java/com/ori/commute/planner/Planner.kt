package com.ori.commute.planner

import com.ori.commute.data.model.Leg
import com.ori.commute.data.model.LegType
import com.ori.commute.data.model.Place
import com.ori.commute.data.model.Plan
import com.ori.commute.data.model.PlanSnapshot
import com.ori.commute.data.model.PlannedLeg
import com.ori.commute.data.model.Route
import com.ori.commute.data.model.Status
import com.ori.commute.data.model.isScheduled
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Pure-Kotlin implementation of docs/03-tech-specs.md#planning-algorithm.
 * All Google access goes through [RoutesGateway]; times are java.time in [zone].
 */
class Planner(
    private val gateway: RoutesGateway,
    private val zone: ZoneId = ZoneId.of("Asia/Jerusalem"),
) {

    suspend fun plan(route: Route, places: Map<String, Place>, now: Instant): PlanSnapshot {
        val errors = RouteValidator.validate(route, places.keys)
        if (errors.isNotEmpty()) {
            return PlanSnapshot(route.id, emptyList(), now, Status.ERROR, MSG_CHAIN)
        }
        val ctx = Ctx(route, segment(route.legs), places, now)

        val plans = planFrom(ctx, start = now)
        if (plans.isNotEmpty()) return PlanSnapshot(route.id, plans, now, Status.OK)

        // FR-3.5: nothing now (Shabbat, after the last train). Show the first plan of the next service day.
        // The spec says "retry once at next day 05:00"; we allow one more day so Friday evening reaches Sunday.
        var probe = now
        repeat(NO_SERVICE_PROBE_DAYS) {
            probe = nextDayAt(probe, FIRST_SERVICE_TIME)
            val next = planFrom(ctx, start = probe)
            if (next.isNotEmpty()) {
                return PlanSnapshot(route.id, next.take(1), now, Status.NO_SERVICE, MSG_NO_SERVICE)
            }
        }
        return PlanSnapshot(route.id, emptyList(), now, Status.NO_SERVICE, MSG_NOTHING_FOUND)
    }

    // ---------------------------------------------------------------- algorithm

    private suspend fun planFrom(ctx: Ctx, start: Instant): List<Plan> {
        val s = ctx.segments.indexOfFirst { it is Segment.Transit }
        if (s < 0) {
            // No scheduled leg: simulate everything from start → one plan.
            val legs = simulate(ctx, ctx.segments, start)
            return listOf(Plan(ctx.route.id, start, legs.lastOrNull()?.end ?: start, legs, ctx.now))
        }
        val preSegs = ctx.segments.subList(0, s)
        val legS = (ctx.segments[s] as Segment.Transit).leg
        val postSegs = ctx.segments.subList(s + 1, ctx.segments.size)

        // 1. Estimate the legs before S.
        var pre = estimate(ctx, preSegs, start)
        val earliest = start + pre.total

        // 2. Candidate departures for leg S.
        val cands = candidates(ctx, legS, earliest)
        if (cands.isEmpty()) return emptyList()

        // 3. Build plans; refine traffic for the first candidate only (the best plan).
        val first = cands.first()
        val firstLeave = first.departure - pre.total
        if (preSegs.any { it is Segment.Drive }) {
            pre = estimate(ctx, preSegs, maxOf(firstLeave, start))
        }

        val built = mutableListOf<Plan>()
        for (batch in cands.chunked(MAX_PARALLEL)) {
            built += coroutineScope {
                batch.map { cand -> async { buildPlan(ctx, cand, legS, pre, postSegs, start) } }.awaitAll()
            }.filterNotNull()
            if (rank(built).size >= MAX_PLANS) break
        }
        return rank(built)
    }

    private suspend fun candidates(ctx: Ctx, leg: Leg, earliest: Instant): List<TransitOption> {
        val all = mutableListOf<TransitOption>()
        all += transitValid(ctx, leg, earliest)
        var queries = 1
        while (all.distinctDepartures() < MAX_PLANS && queries < MAX_CANDIDATE_QUERIES) {
            val last = all.maxOfOrNull { it.departure } ?: break
            val more = transitValid(ctx, leg, last + ONE_MINUTE)
            queries++
            if (more.none { m -> all.none { it.departure == m.departure } }) break
            all += more
        }
        // Distinct departures; if two share a departure keep the one that arrives first.
        return all.sortedWith(compareBy<TransitOption> { it.departure }.thenBy { it.arrival })
            .distinctBy { it.departure }
    }

    private suspend fun buildPlan(
        ctx: Ctx,
        cand: TransitOption,
        legS: Leg,
        pre: Estimate,
        postSegs: List<Segment>,
        start: Instant,
    ): Plan? {
        val leave = cand.departure - pre.total
        if (leave < start) return null

        val legs = mutableListOf<PlannedLeg>()
        var t = leave
        for ((leg, d) in pre.items) {
            legs += plannedSimple(ctx, leg, t, t + d)
            t += d
        }
        legs += plannedTransit(legS, cand, waitMinutes = 0)
        t = cand.arrival

        for (seg in postSegs) {
            when (seg) {
                is Segment.Buffer -> {
                    val end = t + Duration.ofMinutes(seg.leg.minutes.toLong())
                    legs += plannedSimple(ctx, seg.leg, t, end)
                    t = end
                }
                is Segment.Drive -> {
                    val est = estimate(ctx, listOf(seg), t) // traffic at the actual start time
                    for ((leg, d) in est.items) {
                        legs += plannedSimple(ctx, leg, t, t + d)
                        t += d
                    }
                }
                is Segment.Transit -> {
                    val ready = t
                    val opt = transitValid(ctx, seg.leg, ready)
                        .filter { it.departure >= ready }
                        .minWithOrNull(compareBy<TransitOption> { it.arrival }.thenByDescending { it.departure })
                        ?: return null
                    legs += plannedTransit(seg.leg, opt, minutesBetween(ready, opt.departure))
                    t = opt.arrival
                }
            }
        }
        return Plan(ctx.route.id, leave, t, legs, ctx.now)
    }

    /** Sort by arrival, then leave descending; for equal arrivals keep only the latest leave. */
    private fun rank(plans: List<Plan>): List<Plan> =
        plans.sortedWith(compareBy<Plan> { it.arrive }.thenByDescending { it.leave })
            .distinctBy { it.arrive }
            .take(MAX_PLANS)

    // ---------------------------------------------------------------- non-transit legs

    /** Durations of a run of BUFFER/DRIVE segments, starting at [departure]. */
    private suspend fun estimate(ctx: Ctx, segs: List<Segment>, departure: Instant): Estimate {
        val items = mutableListOf<Pair<Leg, Duration>>()
        var t = departure
        for (seg in segs) {
            when (seg) {
                is Segment.Buffer -> items += seg.leg to Duration.ofMinutes(seg.leg.minutes.toLong())
                is Segment.Drive -> {
                    val drives = seg.legs.filter { it.type == LegType.DRIVE }
                    val stops = listOf(ctx.place(drives.first().fromPlaceId)) + drives.map { ctx.place(it.toPlaceId) }
                    val hops = gateway.drive(stops, t)
                    check(hops.size == drives.size) { "Expected ${drives.size} drive durations, got ${hops.size}" }
                    var i = 0
                    for (leg in seg.legs) {
                        items += leg to if (leg.type == LegType.DRIVE) hops[i++] else Duration.ofMinutes(leg.minutes.toLong())
                    }
                }
                is Segment.Transit -> error("estimate() only handles DRIVE and BUFFER legs")
            }
            t = departure + items.fold(Duration.ZERO) { acc, p -> acc + p.second }
        }
        return Estimate(items)
    }

    private suspend fun simulate(ctx: Ctx, segs: List<Segment>, start: Instant): List<PlannedLeg> {
        var t = start
        return estimate(ctx, segs, start).items.map { (leg, d) ->
            plannedSimple(ctx, leg, t, t + d).also { t += d }
        }
    }

    private suspend fun transitValid(ctx: Ctx, leg: Leg, departure: Instant): List<TransitOption> =
        gateway.transit(ctx.place(leg.fromPlaceId), ctx.place(leg.toPlaceId), leg.type, departure)
            .filter { VehicleTypes.matches(it, leg.type) }

    // ---------------------------------------------------------------- output

    private fun plannedSimple(ctx: Ctx, leg: Leg, start: Instant, end: Instant) = PlannedLeg(
        legId = leg.id,
        type = leg.type,
        start = start,
        end = end,
        title = when (leg.type) {
            LegType.DRIVE -> "Drive to ${ctx.place(leg.toPlaceId).name}"
            else -> leg.label.ifBlank { "Wait" }
        },
    )

    private fun plannedTransit(leg: Leg, opt: TransitOption, waitMinutes: Int): PlannedLeg {
        val first = opt.steps.first()
        val last = opt.steps.last()
        val line = first.lineShortName ?: first.lineName
        val title = when (leg.type) {
            LegType.TRAIN -> "Train ${hhmm(first.departure)}"
            LegType.BUS -> if (line != null) "Bus $line" else "Bus ${hhmm(first.departure)}"
            else -> "Transit ${hhmm(first.departure)}"
        }
        return PlannedLeg(
            legId = leg.id,
            type = leg.type,
            start = opt.departure,
            end = opt.arrival,
            title = title,
            lineName = line,
            fromStop = first.departureStop,
            toStop = last.arrivalStop,
            headsign = first.headsign,
            waitBeforeMinutes = waitMinutes,
            walkMinutes = opt.walkMinutes,
        )
    }

    private fun hhmm(i: Instant): String = HHMM.format(i.atZone(zone))

    private fun nextDayAt(i: Instant, time: LocalTime): Instant =
        i.atZone(zone).toLocalDate().plusDays(1).atTime(time).atZone(zone).toInstant()

    // ---------------------------------------------------------------- structure

    private class Ctx(val route: Route, val segments: List<Segment>, val places: Map<String, Place>, val now: Instant) {
        fun place(id: String?): Place = places[id] ?: error("Unknown place $id")
    }

    private class Estimate(val items: List<Pair<Leg, Duration>>) {
        val total: Duration = items.fold(Duration.ZERO) { acc, p -> acc + p.second }
    }

    internal sealed interface Segment {
        data class Buffer(val leg: Leg) : Segment
        /** DRIVE legs, possibly with BUFFER legs between them; sent to Google as one request with intermediates. */
        data class Drive(val legs: List<Leg>) : Segment
        data class Transit(val leg: Leg) : Segment
    }

    companion object {
        const val MAX_PLANS = 4
        private const val MAX_CANDIDATE_QUERIES = 3
        private const val MAX_PARALLEL = 4
        private const val NO_SERVICE_PROBE_DAYS = 2
        private val FIRST_SERVICE_TIME: LocalTime = LocalTime.of(5, 0)
        private val ONE_MINUTE: Duration = Duration.ofMinutes(1)
        private val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        const val MSG_NO_SERVICE = "No service now. First option:"
        const val MSG_NOTHING_FOUND = "No service found in the next two days."
        const val MSG_CHAIN = "No connection found for this route. Check that each leg starts where the last one ended."

        private fun List<TransitOption>.distinctDepartures() = map { it.departure }.distinct().size

        private fun minutesBetween(a: Instant, b: Instant): Int = Duration.between(a, b).toMinutes().toInt()

        /** Split legs into segments; DRIVE legs separated only by BUFFERs form one Drive segment. */
        internal fun segment(legs: List<Leg>): List<Segment> {
            val out = mutableListOf<Segment>()
            var i = 0
            while (i < legs.size) {
                val leg = legs[i]
                when {
                    leg.type.isScheduled -> { out += Segment.Transit(leg); i++ }
                    leg.type == LegType.BUFFER -> { out += Segment.Buffer(leg); i++ }
                    else -> {
                        // Extend the group over BUFFER* DRIVE runs.
                        var end = i
                        var j = i + 1
                        while (j < legs.size && legs[j].type == LegType.BUFFER) j++
                        while (j < legs.size && legs[j].type == LegType.DRIVE) {
                            end = j
                            j++
                            while (j < legs.size && legs[j].type == LegType.BUFFER) j++
                        }
                        out += Segment.Drive(legs.subList(i, end + 1))
                        i = end + 1
                    }
                }
            }
            return out
        }
    }
}
