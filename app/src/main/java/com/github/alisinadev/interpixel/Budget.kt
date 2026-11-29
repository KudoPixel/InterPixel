package com.github.alisinadev.interpixel

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class Budget(val bytes: Long, val days: Int, val start: Long) {
    init {
        require(bytes > 0 && days in 1..366)
    }

    fun end(zone: ZoneId): Long =
        Instant.ofEpochMilli(start).atZone(zone).plusDays(days.toLong()).toInstant().toEpochMilli()

    fun remaining(used: Long): Long = (bytes - used.coerceAtLeast(0)).coerceAtLeast(0)

    fun daysLeft(now: Long, zone: ZoneId): Int {
        if (now >= end(zone)) return 0
        val today = Instant.ofEpochMilli(now.coerceAtLeast(start)).atZone(zone).toLocalDate()
        val last = Instant.ofEpochMilli(end(zone)).atZone(zone).toLocalDate()
        return ChronoUnit.DAYS.between(today, last).toInt().coerceIn(1, days)
    }

    fun daily(used: Long, now: Long, zone: ZoneId): Long? {
        val left = daysLeft(now, zone)
        return if (left > 0) remaining(used) / left else null
    }

    fun weekly(used: Long, now: Long, zone: ZoneId): Long? {
        val left = daysLeft(now, zone)
        return if (left > 0) (remaining(used).toDouble() / left * minOf(7, left)).toLong() else null
    }
}
