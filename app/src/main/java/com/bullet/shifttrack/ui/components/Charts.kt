package com.bullet.shifttrack.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bullet.shifttrack.domain.*
import kotlin.math.min

val ActivityColors = mapOf(
    ActivityType.LOADING to Color(0xFF69D6A0),
    ActivityType.WAITING to Color(0xFFE6B65C),
    ActivityType.AUXILIARY to Color(0xFF559DE5),
    ActivityType.LIGHT_ACTIVITY to Color(0xFF75C9C8),
    ActivityType.DOCUMENTATION to Color(0xFFB39DDB),
    ActivityType.BREAK to Color(0xFF8493A5),
    ActivityType.UNKNOWN to Color(0xFFEF7777)
)

@Composable
fun ActivityDonut(stats: ShiftStatistics) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Activity Breakdown",
                style = MaterialTheme.typography.titleLarge)

            Box(
                Modifier.fillMaxWidth().height(220.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.size(200.dp)) {
                    val stroke = 26.dp.toPx()
                    val diameter =
                        min(size.width, size.height) - stroke

                    val top = Offset(
                        (size.width - diameter) / 2,
                        (size.height - diameter) / 2
                    )

                    var angle = -90f

                    if (stats.elapsed == 0L) {
                        drawCircle(
                            Color.DarkGray,
                            radius = diameter / 2,
                            style = Stroke(stroke)
                        )
                    }

                    ActivityType.entries.forEach { type ->
                        val value = stats.durations[type] ?: 0L

                        val sweep = if (stats.elapsed > 0)
                            value.toFloat() / stats.elapsed * 360f
                        else 0f

                        drawArc(
                            color = ActivityColors.getValue(type),
                            startAngle = angle,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = top,
                            size = Size(diameter, diameter),
                            style = Stroke(stroke)
                        )

                        angle += sweep
                    }
                }

                Column(
                    horizontalAlignment =
                        Alignment.CenterHorizontally
                ) {
                    Text(formatDuration(stats.elapsed),
                        fontSize = 25.sp)
                    Text("TOTAL SHIFT", fontSize = 11.sp)
                }
            }

            ActivityType.entries.forEach { type ->
                val value = stats.durations[type] ?: 0L

                val percent = if (stats.elapsed > 0)
                    value.toDouble() / stats.elapsed * 100
                else 0.0

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(10.dp).background(
                            ActivityColors.getValue(type),
                            RoundedCornerShape(3.dp)
                        )
                    )

                    Spacer(Modifier.width(8.dp))

                    Text(type.label,
                        Modifier.weight(1f), fontSize = 13.sp)

                    Text(formatDuration(value), fontSize = 13.sp)

                    Spacer(Modifier.width(10.dp))

                    Text("%.1f%%".format(percent),
                        fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun HourlyChart(stats: ShiftStatistics) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Hourly Workload",
                style = MaterialTheme.typography.titleLarge)

            Text("Activity distribution per hour",
                fontSize = 12.sp)

            stats.hourly.forEach { hour ->
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(hour.label,
                        Modifier.width(48.dp), fontSize = 12.sp)

                    Canvas(Modifier.weight(1f).height(22.dp)) {
                        var x = 0f

                        ActivityType.entries.forEach { type ->
                            val value = hour.durations[type] ?: 0L
                            val width =
                                size.width * value.toFloat() / 3600000f

                            drawRect(
                                ActivityColors.getValue(type),
                                topLeft = Offset(x, 0f),
                                size = Size(width, size.height)
                            )

                            x += width
                        }
                    }

                    val physical =
                        hour.durations.getValue(ActivityType.LOADING) +
                        hour.durations.getValue(ActivityType.AUXILIARY)

                    Text(
                        "${physical / 60000}m",
                        Modifier.width(42.dp).padding(start = 5.dp),
                        fontSize = 12.sp
                    )
                }
            }

            Text("Right column: physical work per hour",
                fontSize = 11.sp, color = Color.Gray)
        }
    }
}

@Composable
fun TimelineChart(stats: ShiftStatistics) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Shift Timeline",
                style = MaterialTheme.typography.titleLarge)

            Canvas(Modifier.fillMaxWidth().height(40.dp)) {
                if (stats.elapsed > 0 &&
                    stats.intervals.isNotEmpty()
                ) {
                    val start = stats.intervals.first().start

                    stats.intervals.forEach { interval ->
                        val x =
                            (interval.start - start).toFloat() /
                            stats.elapsed * size.width

                        val width =
                            interval.duration.toFloat() /
                            stats.elapsed * size.width

                        drawRect(
                            ActivityColors.getValue(interval.type),
                            topLeft = Offset(x, 0f),
                            size = Size(width, size.height)
                        )
                    }
                }
            }

            Row(Modifier.fillMaxWidth()) {
                Text("Start", fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Text(formatDuration(stats.elapsed),
                    fontSize = 12.sp)
            }

            Text("${stats.intervals.size} activity intervals",
                fontSize = 12.sp)
        }
    }
}

@Composable
fun CycleChart(stats: ShiftStatistics) {
    val cycles = stats.intervals.filter {
        it.type == ActivityType.LOADING ||
        it.type == ActivityType.WAITING
    }.takeLast(40)

    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Loading & Waiting Intervals",
                style = MaterialTheme.typography.titleLarge)

            Text("Last 40 activity intervals", fontSize = 12.sp)

            Canvas(Modifier.fillMaxWidth().height(150.dp)) {
                if (cycles.isNotEmpty()) {
                    val maxValue =
                        (cycles.maxOfOrNull { it.duration } ?: 1L)
                            .coerceAtLeast(1L)

                    val slot = size.width / cycles.size

                    cycles.forEachIndexed { index, item ->
                        val h = item.duration.toFloat() /
                            maxValue * size.height

                        drawRect(
                            color = ActivityColors.getValue(item.type),
                            topLeft = Offset(
                                index * slot,
                                size.height - h
                            ),
                            size = Size(slot * 0.8f, h)
                        )
                    }
                }
            }

            Text("Green: Loading | Amber: Waiting",
                fontSize = 12.sp)
        }
    }
}
