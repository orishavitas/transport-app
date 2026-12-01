package com.ori.commute.planner

import com.ori.commute.data.model.ActiveWindow
import com.ori.commute.data.model.Leg
import com.ori.commute.data.model.LegType
import com.ori.commute.data.model.Place
import com.ori.commute.data.model.Plan
import com.ori.commute.data.model.Route
import com.ori.commute.data.model.Status
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class PlannerTest {

    private val zone = ZoneId.of("Asia/Jerusalem")
    private val sunday = LocalDate.of(2026, 12, 6)
    private val saturday = LocalDate.of(2026, 12, 5)

    private fun place(id: String, name: String) = Place(id, name, "gp-$id", name, 0.0, 0.0)
    private val home = place("h", "Home")
    private val a = place("a", "Place A")
    private val b = place("b", "Station B")
    private val c = place("c", "Station C")
    private val d = place("d", "Place D")
    private val places = listOf(home, a, b, c, d).associateBy { it.id }

    private fun at(date: LocalDate, hhmm: String): Instant =
        date.atTime(LocalTime.parse(hhmm)).atZone(zone).toInstant()

    private fun local(i: Instant): String = i.atZone(zone).toLocalTime().toString()

    private fun opt(dep: Instant, minutes: Long, vehicle: String, line: String? = null, walk: Int = 0) =
        TransitOption(
            departure = dep,
            arrival = dep + Duration.ofMinutes(minutes),
            steps = listOf(
                TransitStep(vehicle, "Line", line, "From stop", "To stop", dep, dep + Duration.ofMinutes(minutes)),
            ),
            walkMinutes = walk,
        )

    private fun train(dep: Instant, minutes: Long = 30) = opt(dep, minutes, "HEAVY_RAIL")
    private fun bus(dep: Instant, minutes: Long = 20, line: String = "125") = opt(dep, minutes, "BUS", line)

    /** Departures every [everyMin] minutes from [first] to [last] (local times on [date]). */
    private fun every(date: LocalDate, first: String, last: String, everyMin: Long): List<Instant> {
        val out = mutableListOf<Instant>()
        var t = at(date, first)
        val end = at(date, last)
        while (t <= end) { out += t; t += Duration.ofMinutes(everyMin) }
        return out
    }

    private val toWork = Route(
        id = "work", name = "To work",
        legs = listOf(
            Leg("1", LegType.DRIVE, "h", "a"),
            Leg("2", LegType.BUFFER, minutes = 3, label = "Drop off"),
            Leg("3", LegType.DRIVE, "a", "b"),
            Leg("4", LegType.BUFFER, minutes = 7, label = "Park and walk to platform"),
            Leg("5", LegType.TRAIN, "b", "c"),
            Leg("6", LegType.BUFFER, minutes = 4, label = "Transfer to bus stop"),
            Leg("7", LegType.BUS, "c", "d"),
            Leg("8", LegType.BUFFER, minutes = 0, label = "Walk to office"),
        ),
        window = ActiveWindow(startMinute = 5 * 60 + 30, endMinute = 10 * 60),
    )

    private val toHome = Route(
        id = "home", name = "To home",
        legs = listOf(
            Leg("1", LegType.BUS, "d", "c"),
            Leg("2", LegType.BUFFER, minutes = 4, label = "Transfer to platform"),
            Leg("3", LegType.TRAIN, "c", "b"),
            Leg("4", LegType.BUFFER, minutes = 5, label = "Walk to car"),
            Leg("5", LegType.DRIVE, "b", "h"),
        ),
        window = ActiveWindow(startMinute = 14 * 60, endMinute = 20 * 60),
    )

    /** Trains B→C every 20 min (30 min ride), buses C→D every 15 min (20 min ride) on [date]. */
    private fun morningTimetable(gw: FakeRoutesGateway, date: LocalDate = sunday) {
        every(date, "06:50", "09:30", 20).forEach { gw.addTransit(b, c, LegType.TRAIN, train(it)) }
        every(date, "07:00", "10:30", 15).forEach { gw.addTransit(c, d, LegType.BUS, bus(it)) }
    }

    private fun Plan.leg(id: String) = legs.first { it.legId == id }

    @Test
    fun `to work normal morning returns 4 plans sorted by arrival with future leave times`() = runTest {
        val gw = FakeRoutesGateway().also { morningTimetable(it) }
        val now = at(sunday, "06:30")

        val snap = Planner(gw, zone).plan(toWork, places, now)

        assertEquals(Status.OK, snap.status)
        assertEquals(4, snap.plans.size)
        assertEquals(snap.plans.sortedBy { it.arrive }, snap.plans)
        assertTrue(snap.plans.all { it.leave > now })
        // Pre-train time = 10 + 3 + 10 + 7 = 30 min, so the first reachable train is 07:10.
        val best = snap.plans.first()
        assertEquals("06:40", local(best.leave))
        assertEquals("Train 07:10", best.leg("5").title)
        assertEquals("08:05", local(best.arrive))
        assertEquals(listOf("08:05", "08:35", "08:50", "09:05"), snap.plans.map { local(it.arrive) })
        // Drive legs are laid out back-to-back from leave with the drop-off buffer between them.
        assertEquals("06:50", local(best.leg("1").end))
        assertEquals("06:53", local(best.leg("3").start))
        assertEquals("07:10", local(best.leg("5").start))
        // Consecutive drives went to Google as one request with an intermediate.
        assertTrue(gw.driveCalls.all { it.first == listOf("Home", "Place A", "Station B") })
    }

    @Test
    fun `heavy traffic drops the first train and picks the next`() = runTest {
        val gw = FakeRoutesGateway().also { morningTimetable(it) }
        gw.driveMinutes = { _, _, _ -> 20 } // +20 min over the two drives
        val now = at(sunday, "06:30")

        val best = Planner(gw, zone).plan(toWork, places, now).plans.first()

        assertEquals("Train 07:30", best.leg("5").title)
        assertEquals("06:40", local(best.leave))
    }

    @Test
    fun `traffic found during refinement makes the first train impossible`() = runTest {
        val gw = FakeRoutesGateway().also { morningTimetable(it) }
        // Light traffic right now, heavy from 06:35 on.
        gw.driveMinutes = { _, _, dep -> if (dep < at(sunday, "06:35")) 10 else 20 }
        val now = at(sunday, "06:30")

        val snap = Planner(gw, zone).plan(toWork, places, now)

        val best = snap.plans.first()
        assertEquals("Train 07:30", best.leg("5").title)
        assertEquals("06:40", local(best.leave))
        assertTrue(snap.plans.none { it.leg("5").title == "Train 07:10" })
    }

    @Test
    fun `same arrival from two trains keeps the later leave`() = runTest {
        val gw = FakeRoutesGateway()
        gw.addTransit(b, c, LegType.TRAIN, train(at(sunday, "07:10")), train(at(sunday, "07:20")))
        gw.addTransit(c, d, LegType.BUS, bus(at(sunday, "08:00")), bus(at(sunday, "09:00")))
        val now = at(sunday, "06:30")

        val snap = Planner(gw, zone).plan(toWork, places, now)

        val best = snap.plans.first()
        assertEquals("08:20", local(best.arrive))
        assertEquals("06:50", local(best.leave))
        assertEquals("Train 07:20", best.leg("5").title)
        assertEquals(1, snap.plans.count { local(it.arrive) == "08:20" })
    }

    @Test
    fun `bus wait is computed between train arrival plus buffer and bus departure`() = runTest {
        val gw = FakeRoutesGateway().also { morningTimetable(it) }
        val snap = Planner(gw, zone).plan(toWork, places, at(sunday, "06:30"))

        // Plan 1: train 07:10 arrives 07:40, +4 = 07:44, bus 07:45 → wait 1.
        val bus1 = snap.plans[0].leg("7")
        assertEquals(1, bus1.waitBeforeMinutes)
        assertEquals("07:45", local(bus1.start))
        assertEquals("Bus 125", bus1.title)
        // Plan 2: train 07:30 arrives 08:00, +4 = 08:04, bus 08:15 → wait 11.
        val bus2 = snap.plans[1].leg("7")
        assertEquals(11, bus2.waitBeforeMinutes)
        assertEquals("08:15", local(bus2.start))
        assertEquals("07:44", local(snap.plans[0].leg("6").end))
    }

    @Test
    fun `transit alternative with wrong vehicle type is rejected`() = runTest {
        val gw = FakeRoutesGateway().also { morningTimetable(it) }
        // Google returned a faster bus for the TRAIN leg; it must not be used.
        gw.addTransit(b, c, LegType.TRAIN, bus(at(sunday, "07:05"), minutes = 15))
        // And a train for the BUS leg.
        gw.addTransit(c, d, LegType.BUS, train(at(sunday, "07:41"), minutes = 5))

        val snap = Planner(gw, zone).plan(toWork, places, at(sunday, "06:30"))

        val best = snap.plans.first()
        assertEquals("Train 07:10", best.leg("5").title)
        assertEquals("07:45", local(best.leg("7").start))
        assertTrue(snap.plans.all { it.leg("5").title != "Train 07:05" })
    }

    @Test
    fun `saturday has no transit and returns NO_SERVICE with the next day plan`() = runTest {
        val gw = FakeRoutesGateway().also { morningTimetable(it, sunday) }
        val now = at(saturday, "10:00")

        val snap = Planner(gw, zone).plan(toWork, places, now)

        assertEquals(Status.NO_SERVICE, snap.status)
        assertEquals(Planner.MSG_NO_SERVICE, snap.message)
        assertEquals(1, snap.plans.size)
        val plan = snap.plans.first()
        assertEquals(sunday, plan.leave.atZone(zone).toLocalDate())
        assertEquals("06:20", local(plan.leave))
        assertEquals("Train 06:50", plan.leg("5").title)
    }

    @Test
    fun `to home runs transit first and drives home with traffic at the real arrival time`() = runTest {
        val gw = FakeRoutesGateway()
        every(sunday, "16:00", "19:00", 15).forEach { gw.addTransit(d, c, LegType.BUS, bus(it)) }
        every(sunday, "16:00", "19:00", 20).forEach { gw.addTransit(c, b, LegType.TRAIN, train(it)) }
        gw.driveMinutes = { _, _, _ -> 25 }
        val now = at(sunday, "16:00")

        val snap = Planner(gw, zone).plan(toHome, places, now)

        assertEquals(Status.OK, snap.status)
        val best = snap.plans.first()
        // Bus 16:00 and 16:15 both make the 16:40 train → same arrival; the later leave wins.
        assertEquals("16:15", local(best.leave))
        assertEquals("Train 16:40", best.leg("3").title)
        assertEquals("17:40", local(best.arrive))
        val drive = best.legs.last()
        assertEquals(LegType.DRIVE, drive.type)
        assertEquals("Drive to Home", drive.title)
        assertEquals("17:15", local(drive.start))
        assertTrue(gw.driveCalls.any { (stops, dep) -> stops == listOf("Station B", "Home") && local(dep) == "17:15" })
        assertEquals(1, snap.plans.count { local(it.arrive) == "17:40" })
    }

    @Test
    fun `DST change day in Israel computes correct local times`() = runTest {
        // Israel leaves DST on Sunday 2026-10-25 at 02:00 (UTC+3 → UTC+2).
        val sat = LocalDate.of(2026, 10, 24)
        val sun = LocalDate.of(2026, 10, 25)
        val gw = FakeRoutesGateway().also { morningTimetable(it, sun) }
        val now = at(sat, "21:00") // still UTC+3

        val snap = Planner(gw, zone).plan(toWork, places, now)

        assertEquals(Status.NO_SERVICE, snap.status)
        // The next-day probe starts at 05:00 local = 03:00Z (UTC+2), not 02:00Z.
        assertTrue(gw.driveCalls.any { it.second == Instant.parse("2026-10-25T03:00:00Z") })
        val plan = snap.plans.single()
        assertEquals("06:20", local(plan.leave))
        assertEquals(Instant.parse("2026-10-25T04:20:00Z"), plan.leave)
        assertEquals("Train 06:50", plan.leg("5").title)
    }

    @Test
    fun `nothing at all for two days returns NO_SERVICE with no plans`() = runTest {
        val gw = FakeRoutesGateway()
        val snap = Planner(gw, zone).plan(toWork, places, at(sunday, "06:30"))
        assertEquals(Status.NO_SERVICE, snap.status)
        assertTrue(snap.plans.isEmpty())
    }

    @Test
    fun `broken chain returns ERROR without calling Google`() = runTest {
        val gw = FakeRoutesGateway().also { morningTimetable(it) }
        val broken = toWork.copy(legs = toWork.legs.map { if (it.id == "5") it.copy(fromPlaceId = "a") else it })

        val snap = Planner(gw, zone).plan(broken, places, at(sunday, "06:30"))

        assertEquals(Status.ERROR, snap.status)
        assertEquals(0, gw.totalCalls)
    }

    @Test
    fun `route without scheduled legs is simulated from now`() = runTest {
        val gw = FakeRoutesGateway()
        val driveOnly = toWork.copy(legs = toWork.legs.take(3))
        val now = at(sunday, "06:30")

        val snap = Planner(gw, zone).plan(driveOnly, places, now)

        assertEquals(Status.OK, snap.status)
        val plan = snap.plans.single()
        assertEquals(now, plan.leave)
        assertEquals("06:53", local(plan.arrive))
        assertNull(plan.legs.first().lineName)
    }

    @Test
    fun `api calls per refresh stay within the budget estimate`() = runTest {
        val gw = FakeRoutesGateway().also { morningTimetable(it) }
        Planner(gw, zone).plan(toWork, places, at(sunday, "06:30"))
        // docs/03-tech-specs.md#api-budget: ≈ 1 drive + up to 3 train + up to 4 bus + 1 refine.
        assertTrue("calls=${gw.totalCalls}", gw.totalCalls <= 12)
    }
}
