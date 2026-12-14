package com.bullet.shifttrack

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bullet.shifttrack.data.*
import com.bullet.shifttrack.domain.*
import com.bullet.shifttrack.ui.components.*

private val CGreen = Color(0xFF69D6A0)
private val CAmber = Color(0xFFE6B65C)
private val CMuted = Color(0xFF8493A5)

@Composable
fun CompactShiftScreen(
    modifier: Modifier,
    active: ShiftEntity?,
    settings: SettingsEntity,
    stats: ShiftStatistics?,
    state: ActivityType,
    lastActivity: EventEntity?,
    now: Long,
    busy: Boolean,
    onStart: (String, String) -> Unit,
    onToggle: () -> Unit,
    onBreak: () -> Unit,
    onNote: () -> Unit,
    onGlass: () -> Unit,
    onOther: () -> Unit,
    onReset: () -> Unit,
    onEnd: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val day = scheduleFor(context, now)
    var overridePlan by remember(active?.id, day) { mutableStateOf<DaySchedule?>(null) }
    var editPlan by remember { mutableStateOf(false) }
    val plan = overridePlan ?: if(day.enabled) day else DaySchedule(true, settings.scheduledStart, settings.scheduledEnd)
    val start = active?.scheduledStart ?: plan.start
    val end = active?.scheduledEnd ?: plan.end
    if(editPlan) {
        var a by remember { mutableStateOf(start) }
        var b by remember { mutableStateOf(end) }
        val draft = DaySchedule(true, a, b)
        AlertDialog(onDismissRequest = { editPlan = false }, title = { Text("Shift schedule") }, text = {
            Column {
                SettingField("Start (HH:mm)", a) { a = it }
                SettingField("End (HH:mm)", b) { b = it }
            }
        }, confirmButton = { TextButton(enabled = draft.valid(), onClick = { overridePlan = draft; editPlan = false }) { Text("Apply") } }, dismissButton = { TextButton(onClick = { editPlan = false }) { Text("Cancel") } })
    }

    val planned =
        ((parseMinutes(end) - parseMinutes(start) + 1440) % 1440)
            .coerceAtLeast(1) * 60000L

    val elapsed = active?.let {
        (now - it.startTime).coerceAtLeast(0)
    } ?: 0L

    val current = active?.let {
        (now - (lastActivity?.timestamp ?: it.startTime))
            .coerceAtLeast(0)
    } ?: 0L

    val loading = active != null && state == ActivityType.LOADING
    val onPause = active != null && state == ActivityType.BREAK

    Column(
        modifier.padding(horizontal = 16.dp)
            .padding(top = 8.dp, bottom = 4.dp)
    ) {

        // Fixed header

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "ShiftTrack",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )

            Text(
                "SHIFT " + (active?.shiftName ?: settings.shiftName),
                color = CGreen,
                fontSize = 13.sp
            )

            IconButton(
                enabled = active != null && !busy,
                onClick = onReset
            ) {
                Icon(
                    Icons.Default.Refresh,
                    contentDescription = "Reset Shift"
                )
            }
        }

        // Scrollable information only

        Column(
            Modifier.weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    (active?.company ?: settings.company) +
                        " | " +
                        (active?.employeeId ?: settings.employeeId),
                    color = CMuted,
                    fontSize = 12.sp
                )

                Text(
                    clock(now, "HH:mm"),
                    color = CMuted,
                    fontSize = 12.sp
                )
            }

            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Scheduled: $start – $end" + if(active == null && !day.enabled) " · Day off" else "", modifier = Modifier.weight(1f))
                if(active == null) TextButton(onClick = { editPlan = true }) { Text("Edit") }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                CompactValue("Elapsed", formatDuration(elapsed))
                CompactValue("Remaining", formatDuration(planned - elapsed))
            }

            LinearProgressIndicator(
                progress = {
                    (elapsed.toFloat() / planned).coerceIn(0f, 1f)
                },
                modifier = Modifier.fillMaxWidth().height(4.dp)
            )

            Column(
                Modifier.fillMaxWidth().padding(vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    if (active == null)
                        "READY TO START"
                    else state.label.uppercase(),
                    color = if (active == null)
                        CMuted
                    else ActivityColors.getValue(state),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )

                Text(
                    formatDuration(current),
                    fontSize = 48.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )

                Text(
                    "${if (active != null) stats?.completedCycles ?: 0 else 0} completed cycles",
                    color = CMuted,
                    fontSize = 12.sp
                )
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Card(Modifier.weight(1f)) {
                    Column(Modifier.padding(10.dp)) {
                        CompactValue(
                            "Loading",
                            formatDuration(
                                if (active != null)
                                    stats?.durations?.get(ActivityType.LOADING) ?: 0L
                                else 0L
                            ),
                            CGreen
                        )
                    }
                }

                Card(Modifier.weight(1f)) {
                    Column(Modifier.padding(10.dp)) {
                        CompactValue(
                            "Waiting",
                            formatDuration(
                                if (active != null)
                                    stats?.durations?.get(ActivityType.WAITING) ?: 0L
                                else 0L
                            ),
                            CAmber
                        )
                    }
                }
            }

            if (active != null) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompactTool(
                        if (onPause) "Resume" else "Break",
                        Icons.Default.Coffee,
                        Modifier.weight(1f),
                        !busy && !loading,
                        onBreak
                    )

                    CompactTool(
                        "Note",
                        Icons.Default.Edit,
                        Modifier.weight(1f),
                        !busy,
                        onNote
                    )

                    CompactTool(
                        "Glass",
                        Icons.Default.Layers,
                        Modifier.weight(1f),
                        !busy,
                        onGlass
                    )

                    CompactTool(
                        "Other",
                        Icons.Default.MoreHoriz,
                        Modifier.weight(1f),
                        !busy && !loading && !onPause,
                        onOther
                    )
                }
            } else {
                Text(
                    "$start - $end",
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    color = CMuted
                )
            }
        }

        // Fixed primary action

        HorizontalDivider()
        Spacer(Modifier.height(8.dp))

        Button(
            onClick = {
                if (active == null) onStart(start, end)
                else onToggle()
            },
            enabled = !busy && !onPause,
            modifier = Modifier.fillMaxWidth().height(90.dp),
            shape = RoundedCornerShape(20.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (loading) CAmber else CGreen,
                contentColor = Color(0xFF101820)
            )
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    if (loading) Icons.Default.Stop
                    else Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp)
                )

                Text(
                    when {
                        active == null -> "START SHIFT"
                        onPause -> "ON BREAK"
                        loading -> "FINISH LOADING"
                        else -> "START LOADING"
                    },
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Box(
            Modifier.fillMaxWidth().height(40.dp),
            contentAlignment = Alignment.Center
        ) {
            if (active != null) {
                TextButton(onClick = onEnd, enabled = !busy) {
                    Text(
                        "End Shift",
                        color = Color(0xFFEF7777),
                        fontSize = 12.sp
                    )
                }
            } else {
                Text(
                    "Ready for a new session",
                    color = CMuted,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun CompactValue(
    label: String,
    value: String,
    color: Color = Color.White
) {
    Column {
        Text(label, color = CMuted, fontSize = 12.sp)
        Text(
            value,
            color = color,
            fontSize = 23.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun CompactTool(
    label: String,
    icon: ImageVector,
    modifier: Modifier,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(62.dp)
    ) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                icon,
                contentDescription = label,
                modifier = Modifier.size(23.dp)
            )
            Spacer(Modifier.height(4.dp))
            Text(label, fontSize = 11.sp)
        }
    }
}
