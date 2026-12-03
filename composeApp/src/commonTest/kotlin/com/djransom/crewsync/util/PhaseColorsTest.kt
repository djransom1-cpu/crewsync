package com.djransom.crewsync.util

import com.djransom.crewsync.data.model.SchedulePhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PhaseColorsTest {
    @Test
    fun readsAndStoresColorsOneWay() {
        assertEquals(0xFF1976D2L, parsePhaseColor("#1976d2"))
        assertEquals(0xFF1976D2L, parsePhaseColor("1976D2"))
        assertNull(parsePhaseColor(""), "blank means colour by status")
        assertNull(parsePhaseColor("#12345"))
        assertNull(parsePhaseColor("blue"))
        assertEquals("#1976D2", normalizePhaseColor(" #1976d2 "))
        assertEquals("", normalizePhaseColor("blue"))
    }

    @Test
    fun aTradeKeepsItsMostCommonColor() {
        val phases = listOf(
            SchedulePhase(id = "a", trade = "Electrical", color = "#1976D2"),
            SchedulePhase(id = "b", trade = "electrical ", color = "#1976d2"),
            SchedulePhase(id = "c", trade = "Electrical", color = "#D32F2F"),
            SchedulePhase(id = "d", trade = "Plumbing")
        )
        assertEquals("#1976D2", tradeColor(phases, "ELECTRICAL"))
        assertEquals("", tradeColor(phases, "Plumbing"))
        assertEquals("", tradeColor(phases, ""))
        assertEquals(listOf("c"), phasesToRecolor(phases, "Electrical", "#1976D2").map { it.id })
        assertEquals(listOf("a", "b", "c"), phasesToRecolor(phases, "Electrical", "").map { it.id }, "clearing takes all of them back to status")
        assertEquals(emptyList(), phasesToRecolor(phases, " ", "#1976D2"))
    }
}
