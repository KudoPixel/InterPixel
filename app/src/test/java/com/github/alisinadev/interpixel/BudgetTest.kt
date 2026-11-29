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

    @Test fun excludedUsageChangesOnlyAccountedConsumption() {
        val adjusted = budget.copy(excludedBytes = 100_000_000L)
        assertEquals(4_000_000_000L, adjusted.bytes)
        assertEquals(budget.start, adjusted.start)
        assertEquals(budget.end(zone), adjusted.end(zone))
        assertEquals(200_000_000L, adjusted.adjustedUsage(300_000_000L))
        assertEquals(3_800_000_000L, adjusted.remaining(300_000_000L))
        assertEquals(135_714_285L, adjusted.daily(300_000_000L, start, zone)!!)
        assertEquals(950_000_000L, adjusted.weekly(300_000_000L, start, zone)!!)
    }

    @Test fun excludedUsageCannotMakeConsumptionNegative() {
        val adjusted = budget.copy(excludedBytes = 500_000_000L)
        assertEquals(0L, adjusted.adjustedUsage(300_000_000L))
        assertEquals(budget.bytes, adjusted.remaining(300_000_000L))
        assertEquals(0L, Budget(budget.bytes, budget.days, start).excludedBytes)
    }

    @Test fun resetUsesRemainingData() {
        val reset = Budget(2_000_000_000L, 10, start)
        assertEquals(200_000_000L, reset.daily(0, start, zone)!!)
    }
}
