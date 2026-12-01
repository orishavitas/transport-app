package com.ori.commute.planner

import com.ori.commute.data.model.ActiveWindow
import com.ori.commute.data.model.Plan
import com.ori.commute.data.model.PlanSnapshot
import com.ori.commute.data.model.Status
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ModelSerializationTest {
    @Test
    fun `snapshot round-trips with ISO instants`() {
        val t = Instant.parse("2026-12-06T04:40:00Z")
        val snap = PlanSnapshot("work", listOf(Plan("work", t, t.plusSeconds(3600), emptyList(), t)), t, Status.OK)
        val json = Json.encodeToString(snap)
        assertTrue(json, json.contains("\"2026-12-06T04:40:00Z\""))
        assertEquals(snap, Json.decodeFromString<PlanSnapshot>(json))
    }

    @Test
    fun `window days serialize by name`() {
        val w = ActiveWindow(startMinute = 330, endMinute = 600)
        val json = Json { encodeDefaults = true }.encodeToString(w)
        assertTrue(json, json.contains("SUNDAY"))
        assertEquals(w, Json.decodeFromString<ActiveWindow>(json))
    }
}
