package com.github.alisinadev.interpixel

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repository = UsageRepository(this)
        setContent {
            val dark = isSystemInDarkTheme()
            val colors = when {
                Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(this)
                Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(this)
                dark -> darkColorScheme()
                else -> lightColorScheme()
            }
            MaterialTheme(colorScheme = colors) { Dashboard(repository, this) }
        }
    }
}

private fun formatBytes(bytes: Long?): String {
    if (bytes == null) return "—"
    return when {
        bytes >= 1_000_000_000 -> String.format(Locale.US, "%.2f GB", bytes / 1e9)
        bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1e6)
        bytes >= 1_000 -> String.format(Locale.US, "%.1f KB", bytes / 1e3)
        else -> "$bytes B"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Dashboard(repo: UsageRepository, activity: ComponentActivity) {
    var generation by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf(Network.MOBILE) }
    var sources by remember { mutableStateOf(Network.entries.map { Source(it) }) }
    var access by remember { mutableStateOf(repo.hasUsageAccess()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val zone = ZoneId.systemDefault()
    var usage by remember { mutableStateOf<Usage?>(null) }
    var loading by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<String?>(null) }
    val source = sources.first { it.network == selected }
    val budget = remember(source, generation) { repo.budget(source) }
    val phonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        generation++
    }

    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) generation++
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(generation) {
        access = repo.hasUsageAccess()
        sources = withContext(Dispatchers.IO) { repo.sources() }
        now = System.currentTimeMillis()
    }
    LaunchedEffect(source, budget, access, generation, now) {
        usage = null
        loading = false
        if (access && source.available) {
            loading = true
            try {
                usage = withContext(Dispatchers.IO) { repo.load(source, budget, now, zone) }
            } finally { loading = false }
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("InterPixel", fontWeight = FontWeight.SemiBold) },
            actions = {
                IconButton(onClick = { generation++ }) {
                    Icon(Icons.Outlined.Refresh, "Refresh")
                }
            })
    }) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!access) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Outlined.DataUsage, null)
                            Text("Usage access", style = MaterialTheme.typography.titleLarge)
                            Text("Allow access to view your device’s data usage.")
                            Button(onClick = {
                                activity.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                            }) { Text("Open settings") }
                        }
                    }
                }
            } else {
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Network.entries.forEach { network ->
                            FilterChip(selected = network == selected, onClick = { selected = network },
                                label = { Text(network.label) },
                                leadingIcon = {
                                    Icon(when (network) {
                                        Network.WIFI -> Icons.Outlined.Wifi
                                        Network.MOBILE -> Icons.Outlined.SignalCellularAlt
                                        else -> Icons.Outlined.SimCard
                                    }, null, Modifier.size(18.dp))
                                })
                        }
                    }
                }
                if (!source.available) {
                    item {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("SIM usage unavailable", style = MaterialTheme.typography.titleMedium)
                                Text("Your device may only provide combined mobile usage.")
                                if (activity.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                                    TextButton(onClick = { phonePermission.launch(Manifest.permission.READ_PHONE_STATE) }) { Text("Allow phone access") }
                                TextButton(onClick = { selected = Network.MOBILE }) { Text("View mobile usage") }
                            }
                        }
                    }
                }
                item {
                    BudgetCard(budget, usage?.cycleBytes, now, zone,
                        onEdit = { dialog = "edit" }, onReset = { dialog = "reset" },
                        onAdjust = { dialog = "adjust" })
                }
                if (source.available) {
                    item {
                        Text("Today", style = MaterialTheme.typography.labelLarge)
                        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(formatBytes(usage?.todayBytes), style = MaterialTheme.typography.headlineMedium)
                    }
                    item { HistoryChart(usage?.days.orEmpty().takeLast(14)) }
                    item { Text("Daily history", style = MaterialTheme.typography.titleMedium) }
                    items(usage?.days.orEmpty().asReversed(), key = { it.date.toEpochDay() }) { day ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(day.date.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)))
                            Text(formatBytes(day.bytes), fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
    if (dialog == "adjust" && budget != null) {
        UsageAdjustmentDialog(budget.excludedBytes, onDismiss = { dialog = null }) { excluded ->
            repo.save(source, budget.copy(excludedBytes = excluded))
            dialog = null
            generation++
        }
    } else if (dialog != null && dialog != "adjust") {
        BudgetDialog(budget, dialog == "reset", onDismiss = { dialog = null }, onClear = {
            repo.clear(source); dialog = null; generation++
        }) { bytes, days ->
            val start = if (dialog == "reset") System.currentTimeMillis() else budget?.start ?: System.currentTimeMillis()
            val excluded = if (dialog == "reset") 0L else budget?.excludedBytes ?: 0L
            repo.save(source, Budget(bytes, days, start, excluded))
            dialog = null
            generation++
        }
    }
}

@Composable
private fun BudgetCard(budget: Budget?, rawUsed: Long?, now: Long, zone: ZoneId, onEdit: () -> Unit, onReset: () -> Unit, onAdjust: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Data budget", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, "Edit budget") }
            }
            if (budget == null) {
                Text("No budget set", style = MaterialTheme.typography.headlineSmall)
                Button(onClick = onEdit) { Text("Set budget") }
            } else {
                val left = budget.daysLeft(now, zone)
                val used = rawUsed?.let(budget::adjustedUsage)
                Text(formatBytes(rawUsed?.let(budget::remaining)), style = MaterialTheme.typography.displaySmall)
                Text("Remaining · $left days left", style = MaterialTheme.typography.bodyMedium)
                if (used != null) {
                    val progress = (used.toDouble() / budget.bytes).coerceIn(0.0, 1.0).toFloat()
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(),
                        color = if (used > budget.bytes) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
                Text("${formatBytes(used)} used / ${formatBytes(budget.bytes)}", style = MaterialTheme.typography.labelMedium)
                if (budget.excludedBytes > 0) {
                    Text("${formatBytes(budget.excludedBytes)} excluded", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Daily allowance", style = MaterialTheme.typography.labelMedium)
                        Text(formatBytes(rawUsed?.let { budget.daily(it, now, zone) }), style = MaterialTheme.typography.titleLarge)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Weekly allowance", style = MaterialTheme.typography.labelMedium)
                        Text(formatBytes(rawUsed?.let { budget.weekly(it, now, zone) }), style = MaterialTheme.typography.titleLarge)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onAdjust, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Adjust usage")
                    }
                    TextButton(onClick = onReset, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.RestartAlt, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Reset cycle")
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryChart(days: List<DayUsage>) {
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.surfaceVariant
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Last 14 days", style = MaterialTheme.typography.titleMedium)
            if (days.none { it.bytes != null }) {
                Text("No usage data", style = MaterialTheme.typography.bodyMedium)
            } else {
                val high = days.maxOf { it.bytes ?: 0 }.coerceAtLeast(1)
                Text(formatBytes(high), style = MaterialTheme.typography.labelSmall)
                Canvas(Modifier.fillMaxWidth().height(128.dp).semantics {
                    contentDescription = days.joinToString("; ") { "${it.date}: ${formatBytes(it.bytes)}" }
                }) {
                    val step = size.width / days.size
                    days.forEachIndexed { i, day ->
                        val height = if (day.bytes == null) 3.dp.toPx() else
                            (size.height * (day.bytes.toDouble() / high).toFloat()).coerceAtLeast(2.dp.toPx())
                        drawRoundRect(
                            color = if (day.bytes == null) muted else primary,
                            topLeft = Offset(step * i + step * 0.17f, size.height - height),
                            size = Size(step * 0.66f, height),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    val format = DateTimeFormatter.ofPattern("MMM d", Locale.US)
                    Text(days.first().date.format(format), style = MaterialTheme.typography.labelSmall)
                    Text(days.last().date.format(format), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun BudgetDialog(budget: Budget?, reset: Boolean, onDismiss: () -> Unit, onClear: () -> Unit, onSave: (Long, Int) -> Unit) {
    var amount by remember { mutableStateOf(if (!reset && budget != null) (budget.bytes / 1e6).toString() else "") }
    var duration by remember { mutableStateOf(if (reset) "30" else budget?.days?.toString() ?: "30") }
    val mb = amount.toDoubleOrNull()
    val days = duration.toIntOrNull()
    val valid = mb != null && mb.isFinite() && mb in 0.001..1_000_000_000.0 && days != null && days in 1..366
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (reset) "Reset cycle" else "Data budget") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (reset) Text("Start a new cycle with your available data and remaining days.")
                OutlinedTextField(amount, { amount = it }, label = { Text(if (reset) "Available data (MB)" else "Data limit (MB)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(duration, { duration = it }, label = { Text(if (reset) "Remaining days" else "Cycle length (days)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                if (!reset && budget != null) TextButton(onClick = onClear) { Text("Remove budget") }
            }
        },
        confirmButton = {
            Button(enabled = valid, onClick = { onSave((mb!! * 1e6).toLong(), days!!) }) {
                Text(if (reset) "Reset" else "Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun UsageAdjustmentDialog(excludedBytes: Long, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    var amount by remember(excludedBytes) {
        mutableStateOf(java.math.BigDecimal.valueOf(excludedBytes, 6).stripTrailingZeros().toPlainString())
    }
    val bytes = amount.trim().toBigDecimalOrNull()?.let { mb ->
        if (mb.signum() >= 0 && mb <= java.math.BigDecimal("1000000000")) {
            runCatching { mb.movePointRight(6).longValueExact() }.getOrNull()
        } else null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Adjust usage") },
        text = {
            OutlinedTextField(
                value = amount,
                onValueChange = { amount = it },
                label = { Text("Total excluded (MB)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true
            )
        },
        confirmButton = {
            Button(enabled = bytes != null, onClick = { bytes?.let(onSave) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
