package com.bullet.shifttrack

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bullet.shifttrack.data.SettingsEntity
import java.time.LocalTime

@Composable
fun SettingsScreen(
    settings: SettingsEntity,
    onSave: (SettingsEntity) -> Unit
) {
    var company by remember(settings) {
        mutableStateOf(settings.company)
    }

    var employee by remember(settings) {
        mutableStateOf(settings.employeeId)
    }

    var department by remember(settings) {
        mutableStateOf(settings.department)
    }

    var zone by remember(settings) {
        mutableStateOf(settings.workZone)
    }

    var shift by remember(settings) {
        mutableStateOf(settings.shiftName)
    }

    var start by remember(settings) {
        mutableStateOf(settings.scheduledStart)
    }

    var end by remember(settings) {
        mutableStateOf(settings.scheduledEnd)
    }

    var breakTime by remember(settings) {
        mutableStateOf(settings.breakMinutes.toString())
    }

    var language by remember(settings) {
        mutableStateOf(settings.aiLanguage)
    }

    var anonymous by remember(settings) {
        mutableStateOf(settings.anonymiseAiData)
    }

    val valid = runCatching {
        require(start.matches(Regex("[0-9]{2}:[0-9]{2}")))
        require(end.matches(Regex("[0-9]{2}:[0-9]{2}")))
        require(LocalTime.parse(start) != LocalTime.parse(end))
        require(company.isNotBlank())
        require(employee.isNotBlank())
        require(breakTime.toInt() in 0..180)
    }.isSuccess

    Text("EMPLOYEE PROFILE", color = Color(0xFF69D6A0))

    SettingField("Company", company) { company = it }
    SettingField("Employee ID", employee) { employee = it }
    SettingField("Department", department) { department = it }
    SettingField("Work zone", zone) { zone = it }

    HorizontalDivider()

    Text("SHIFT CONFIGURATION", color = Color(0xFF69D6A0))

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("A", "B", "C", "D").forEach { name ->
            FilterChip(
                selected = shift == name,
                onClick = { shift = name },
                label = { Text("Shift $name") }
            )
        }
    }

    WeeklySchedulePanel()
    Text("Fallback schedule for days off")
    SettingField("Start time (HH:mm)", start) { start = it }
    SettingField("End time (HH:mm)", end) { end = it }
    SettingField("Break minutes", breakTime) { breakTime = it }

    if (valid) {
        val duration =
            (parseMinutes(end) - parseMinutes(start) + 1440) % 1440

        Text("Scheduled duration: ${duration / 60}h ${duration % 60}m")
    }

    Text("Time zone: " + java.time.ZoneId.systemDefault().id)

    HorizontalDivider()

    Button(
        enabled = valid,
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            onSave(
                settings.copy(
                    company = company.trim(),
                    employeeId = employee.trim(),
                    department = department.trim(),
                    workZone = zone.trim(),
                    shiftName = shift,
                    scheduledStart = start,
                    scheduledEnd = end,
                    breakMinutes = breakTime.toInt(),
                    aiLanguage = language,
                    anonymiseAiData = anonymous
                )
            )
        }
    ) {
        Text("Save Settings")
    }


}

@Composable
fun SettingField(
    label: String,
    value: String,
    onChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}


@Composable
fun SettingsAbout() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val info = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
    @Suppress("DEPRECATION")
    val build = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ShiftTrack", style = MaterialTheme.typography.headlineMedium)
            Text("by Secondhand Tools")
            Text("Version ${info.versionName} · Build $build")
            Text("Android ${android.os.Build.VERSION.RELEASE} · Database schema 4")
            Text("Local storage · Offline tracking")
            HorizontalDivider()
            Text("SECONDHAND TOOLS", style = MaterialTheme.typography.titleLarge)
            Text("Designed & developed in Ireland")
            Text("© 2026 Secondhand Tools")
            Text("All rights reserved.")
        }
    }
}

@Composable
fun SettingsHub(settings: SettingsEntity, database: com.bullet.shifttrack.data.ShiftDatabase, onSave: (SettingsEntity) -> Unit) {
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    androidx.activity.compose.BackHandler(enabled = page.isNotEmpty()) { page = "" }
    if (page.isEmpty()) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)
        Text("PREFERENCES", color = MaterialTheme.colorScheme.primary)
        SettingsLink("Work Profile", "Company, employee and shift schedule") { page = "Work Profile" }
        SettingsLink("Motion Tracking", "Sensors, steps and stride length") { page = "Motion Tracking" }
        Text("DATA MANAGEMENT", color = MaterialTheme.colorScheme.primary)
        SettingsLink("Reports & Export", "PDF, CSV and JSON") { page = "Reports & Export" }
        SettingsLink("Backup & Restore", "Protect and restore your data") { page = "Backup & Restore" }
        Text("SYSTEM", color = MaterialTheme.colorScheme.primary)
        SettingsLink("Diagnostics", "Health check and technical logs") { page = "Diagnostics" }
        SettingsLink("About ShiftTrack", "Version and developer information") { page = "About ShiftTrack" }
        Text("by Secondhand Tools", style = MaterialTheme.typography.bodySmall)
    } else {
        TextButton(onClick = { page = "" }) { Text("‹ Settings") }
        Text(page, style = MaterialTheme.typography.headlineSmall)
        when (page) {
            "Work Profile" -> SettingsScreen(settings, onSave)
            "Motion Tracking" -> MotionSettings()
            "Reports & Export" -> DataManagementPanel(database, includeBackup = false)
            "Backup & Restore" -> BackupPanel(database)
            "Diagnostics" -> DiagnosticsPanel(database)
            "About ShiftTrack" -> SettingsAbout()
        }
    }
}

@Composable
private fun SettingsLink(title: String, description: String, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.headlineSmall)
        }
    }
}


data class DaySchedule(val enabled: Boolean, val start: String, val end: String) {
    fun valid(): Boolean = runCatching {
        require(start.matches(Regex("[0-9]{2}:[0-9]{2}")) && end.matches(Regex("[0-9]{2}:[0-9]{2}")))
        require(LocalTime.parse(start) != LocalTime.parse(end))
    }.isSuccess
    fun minutes(): Int = if (valid()) (parseMinutes(end)-parseMinutes(start)+1440)%1440 else 0
}

fun weeklySchedule(context: android.content.Context): List<DaySchedule> {
    val prefs = context.getSharedPreferences("weekly_schedule", 0)
    return (0..6).map { i ->
        val default = DaySchedule(false, "09:00", "17:00")
        val saved = DaySchedule(prefs.getBoolean("enabled$i", default.enabled), prefs.getString("start$i", default.start) ?: default.start, prefs.getString("end$i", default.end) ?: default.end)
        if(saved.valid()) saved else default
    }
}

fun scheduleFor(context: android.content.Context, now: Long): DaySchedule = weeklySchedule(context)[java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).dayOfWeek.value-1]

@Composable
fun WeeklySchedulePanel() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var days by remember { mutableStateOf(weeklySchedule(context)) }
    var saved by remember { mutableStateOf(false) }
    fun update(i: Int, day: DaySchedule) { days = days.mapIndexed { j, d -> if(i == j) day else d }; saved = false }
    Text("WEEKLY SHIFT SCHEDULE", color = MaterialTheme.colorScheme.primary)
    days.forEachIndexed { i, day ->
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Checkbox(checked = day.enabled, onCheckedChange = { update(i, day.copy(enabled = it)) })
            Text(java.time.DayOfWeek.of(i+1).getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.UK), modifier = Modifier.weight(1f))
            Text(if(day.enabled) "${day.minutes()/60}h ${day.minutes()%60}m" else "Day off")
        }
        if(day.enabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(day.start, { update(i, day.copy(start = it)) }, label = { Text("Start") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(day.end, { update(i, day.copy(end = it)) }, label = { Text("End") }, singleLine = true, modifier = Modifier.weight(1f))
            }
        }
    }
    val minutes = days.filter { it.enabled }.sumOf { it.minutes() }
    Text("Weekly scheduled time: ${minutes/60}h ${minutes%60}m")
    Button(enabled = days.all { it.valid() }, modifier = Modifier.fillMaxWidth(), onClick = {
        val editor = context.getSharedPreferences("weekly_schedule", 0).edit()
        days.forEachIndexed { i, d -> editor.putBoolean("enabled$i", d.enabled).putString("start$i", d.start).putString("end$i", d.end) }
        editor.apply()
        saved = true
    }) { Text(if(saved) "Schedule saved" else "Save Schedule") }
}
