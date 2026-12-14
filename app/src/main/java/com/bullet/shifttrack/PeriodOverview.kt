package com.bullet.shifttrack

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bullet.shifttrack.data.*
import com.bullet.shifttrack.domain.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import java.time.*

@Composable
fun PeriodOverview(db: ShiftDatabase, shifts: List<ShiftEntity>) {
    var days by remember { mutableStateOf(0) }
    var results by remember { mutableStateOf<List<ShiftStatistics>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    Text("PERIOD OVERVIEW", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(0,7,30,-1).forEach { d ->
            FilterChip(selected = days == d, onClick = { days = d }, label = { Text(when(d){0 -> "Shift"; -1 -> "All"; else -> "${d}d"}) })
        }
    }
    LaunchedEffect(days, shifts) {
        results = emptyList(); error = false
        if(days == 0) { loading = false; return@LaunchedEffect }
        loading = true
        try {
            val cutoff = if(days < 0) Long.MIN_VALUE else LocalDate.now(java.time.ZoneId.systemDefault()).minusDays((days-1).toLong()).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val selected = shifts.filter { !it.isTest && it.deletedAt == null && it.endTime != null && it.startTime >= cutoff }
            if (selected.isEmpty()) { loading = false; return@LaunchedEffect }
            val flows = selected.map { shift ->
                combine(db.dao().observeEvents(shift.id), db.dao().observeProduction(shift.id)) { events, production ->
                    AnalyticsEngine.calculate(shift, events, production)
                }
            }
            combine(flows) { values -> values.toList() }.collect { values ->
                results = values
                loading = false
            }
        } catch(e: kotlinx.coroutines.CancellationException) { throw e } catch(e: Exception) { error = true } finally { loading = false }
    }
    if(days != 0) {
        if(loading) Text("Calculating...") else if(error) Text("Could not load period") else {
            Text("Completed work shifts: ${results.size}")
            Text("Elapsed: ${formatDuration(results.sumOf { it.elapsed })}")
            Text("Sheets: ${results.sumOf { it.sheetCount }}")
            Text("Cycles: ${results.sumOf { it.completedCycles }}")
            Text("Physical work: ${formatDuration(results.sumOf { it.physicalWork })}")
            Text("Glass area: %.2f m²".format(results.sumOf { it.productionArea }))
            Text("Estimated mass: %.2f kg".format(results.sumOf { it.productionMass }))
            val total = results.sumOf { it.elapsed }.coerceAtLeast(1L)
            ActivityType.entries.forEach { type ->
                val duration = results.sumOf { it.durations[type] ?: 0L }
                Text("${type.label}: ${formatDuration(duration)}")
                LinearProgressIndicator(progress = { (duration.toFloat()/total).coerceIn(0f,1f) }, modifier = Modifier.fillMaxWidth())
            }
            Text("Completed shifts only. Test and deleted shifts excluded.")
        }
    }
}
