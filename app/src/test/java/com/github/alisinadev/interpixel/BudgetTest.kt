package com.github.alisinadev.interpixel

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class BudgetTest {
    private val zone = ZoneId.of("Asia/Kabul")
    private val start = Instant.parse("2026-11-29T08:00:00Z").toEpochMilli()
    private val budget = Budget(4_000_000_000L, 28, start)

    @Test fun initialAllowances() {
        assertEquals(142_857_142L, budget.daily(0, start, zone)!!)
        assertEquals(1_000_000_000L, budget.weekly(0, start, zone)!!)
    }

    @Test fun expiredAndOverBudget() {
        assertEquals(0L, budget.remaining(5_000_000_000L))
        assertEquals(0, budget.daysLeft(budget.end(zone), zone))
        assertNull(budget.daily(0, budget.end(zone), zone))
    }

    @Test fun resetUsesRemainingData() {
        val reset = Budget(2_000_000_000L, 10, start)
        assertEquals(200_000_000L, reset.daily(0, start, zone)!!)
    }
}
