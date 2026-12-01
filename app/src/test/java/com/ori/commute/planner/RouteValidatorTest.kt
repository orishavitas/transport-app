package com.ori.commute.planner

import com.ori.commute.data.model.ActiveWindow
import com.ori.commute.data.model.Leg
import com.ori.commute.data.model.LegType
import com.ori.commute.data.model.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteValidatorTest {
    private val ids = setOf("h", "a", "b", "c")
    private fun route(vararg legs: Leg) = Route("work", "To work", legs.toList(), ActiveWindow(startMinute = 0, endMinute = 60))

    @Test
    fun `valid chain with buffers has no errors`() {
        val r = route(
            Leg("1", LegType.DRIVE, "h", "a"),
            Leg("2", LegType.BUFFER, minutes = 3),
            Leg("3", LegType.DRIVE, "a", "b"),
            Leg("4", LegType.TRAIN, "b", "c"),
        )
        assertTrue(RouteValidator.validate(r, ids).isEmpty())
    }

    @Test
    fun `leg that does not start where the previous ended is flagged`() {
        val r = route(
            Leg("1", LegType.DRIVE, "h", "a"),
            Leg("2", LegType.BUFFER, minutes = 3),
            Leg("3", LegType.TRAIN, "b", "c"),
        )
        val errors = RouteValidator.validate(r, ids)
        assertEquals(listOf(2), errors.map { it.legIndex })
    }

    @Test
    fun `missing and unknown places are flagged`() {
        val r = route(
            Leg("1", LegType.DRIVE, "h", null),
            Leg("2", LegType.DRIVE, "a", "zzz"),
        )
        assertEquals(listOf(0, 1), RouteValidator.validate(r, ids).map { it.legIndex })
    }

    @Test
    fun `route of only buffers is invalid`() {
        assertEquals(1, RouteValidator.validate(route(Leg("1", LegType.BUFFER, minutes = 5)), ids).size)
    }
}
