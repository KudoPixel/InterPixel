package com.github.alisinadev.interpixel

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Process
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class Network(val label: String) {
    MOBILE("Mobile"), SIM1("SIM 1"), SIM2("SIM 2"), WIFI("Wi-Fi")
}

data class Source(val network: Network, val subscriberId: String? = null, val subscriptionId: Int? = null) {
    val available: Boolean get() = network == Network.MOBILE || network == Network.WIFI || subscriberId != null
    val key: String get() = if (subscriptionId != null) "${network.name}_$subscriptionId" else network.name
}

data class DayUsage(val date: LocalDate, val bytes: Long?)
data class Usage(val days: List<DayUsage>, val cycleBytes: Long?, val todayBytes: Long?)

@Suppress("DEPRECATION")
class UsageRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences("budgets", Context.MODE_PRIVATE)
    private val stats = requireNotNull(context.getSystemService(NetworkStatsManager::class.java))

    fun hasUsageAccess(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        return ops?.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) ==
            AppOpsManager.MODE_ALLOWED
    }

    @SuppressLint("MissingPermission", "HardwareIds")
    fun sources(): List<Source> {
        val result = Network.entries.associateWith { Source(it) }.toMutableMap()
        if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            try {
                val manager = context.getSystemService(SubscriptionManager::class.java)
                val phone = context.getSystemService(TelephonyManager::class.java)
                manager?.activeSubscriptionInfoList.orEmpty().forEach { info ->
                    val network = when (info.simSlotIndex) {
                        0 -> Network.SIM1
                        1 -> Network.SIM2
                        else -> return@forEach
                    }
                    val id = runCatching { phone?.createForSubscriptionId(info.subscriptionId)?.subscriberId }
                        .getOrNull()?.takeIf { it.isNotBlank() }
                    result[network] = Source(network, id, info.subscriptionId)
                }
            } catch (_: SecurityException) {
                // Individual subscription statistics are optional.
            }
        }
        return Network.entries.map { result.getValue(it) }
    }

    fun budget(source: Source): Budget? {
        val bytes = prefs.getLong("${source.key}.bytes", 0)
        val start = prefs.getLong("${source.key}.start", 0)
        val days = prefs.getInt("${source.key}.days", 30)
        val excluded = prefs.getLong("${source.key}.excludedBytes", 0).coerceAtLeast(0)
        return if (bytes > 0 && start > 0 && days in 1..366) Budget(bytes, days, start, excluded) else null
    }

    fun save(source: Source, budget: Budget) {
        prefs.edit().putLong("${source.key}.bytes", budget.bytes)
            .putLong("${source.key}.start", budget.start)
            .putInt("${source.key}.days", budget.days)
            .putLong("${source.key}.excludedBytes", budget.excludedBytes).apply()
    }

    fun clear(source: Source) {
        prefs.edit().remove("${source.key}.bytes").remove("${source.key}.start")
            .remove("${source.key}.days").remove("${source.key}.excludedBytes").apply()
    }

    private fun query(source: Source, start: Long, end: Long): Long? {
        if (!source.available) return null
        if (end <= start) return 0
        return try {
            val type = if (source.network == Network.WIFI) ConnectivityManager.TYPE_WIFI else ConnectivityManager.TYPE_MOBILE
            stats.querySummaryForDevice(type, source.subscriberId, start, end)?.let {
                it.rxBytes + it.txBytes
            }
        } catch (_: Exception) { null }
    }

    fun load(source: Source, budget: Budget?, now: Long, zone: ZoneId): Usage {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val history = (29 downTo 0).map { offset ->
            val date = today.minusDays(offset.toLong())
            val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = minOf(now, date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            DayUsage(date, query(source, start, end))
        }
        val cycle = budget?.let { query(source, it.start, minOf(now, it.end(zone))) }
        return Usage(history, cycle, history.last().bytes)
    }
}
