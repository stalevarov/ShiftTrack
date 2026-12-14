package com.bullet.shifttrack

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bullet.shifttrack.domain.*
import com.bullet.shifttrack.ui.components.*
import java.util.Locale

@Composable
fun AnalyticsScreen(stats: ShiftStatistics) {

    MetricPair(
        "Total shift", formatDuration(stats.elapsed),
        "Net working time", formatDuration(stats.netTime)
    )

    MetricPair(
        "Physical work", formatDuration(stats.physicalWork),
        "Total activity", formatDuration(stats.totalActivity)
    )

    val physicalPercent = if (stats.netTime > 0)
        stats.physicalWork.toDouble() / stats.netTime * 100
    else 0.0

    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Physical Work Ratio")

            Text(
                String.format(
                    Locale.UK,
                    "%.1f%% of net shift",
                    physicalPercent
                ),
                style = MaterialTheme.typography.headlineMedium
            )

            LinearProgressIndicator(
                progress = {
                    (physicalPercent / 100)
                        .toFloat().coerceIn(0f, 1f)
                },
                modifier = Modifier.fillMaxWidth()
            )

            Text("Time-based metric, not a medical risk score.")
        }
    }

    ActivityDonut(stats)
    HourlyChart(stats)
    TimelineChart(stats)
    CycleChart(stats)

    Text("CYCLE STATISTICS", color = Color(0xFF69D6A0))

    Metric(
        "Completed loading cycles",
        stats.completedCycles.toString(),
        Modifier.fillMaxWidth()
    )

    MetricPair(
        "Average loading", formatDuration(stats.averageLoading),
        "Average waiting", formatDuration(stats.averageWaiting)
    )

    MetricPair(
        "Median loading", formatDuration(stats.medianLoading),
        "Median waiting", formatDuration(stats.medianWaiting)
    )

    MetricPair(
        "Longest loading", formatDuration(stats.longestLoading),
        "Longest waiting", formatDuration(stats.longestWaiting)
    )

    Text("PRODUCTION STATISTICS", color = Color(0xFF69D6A0))

    MetricPair(
        "Glass area", "%.2f m²".format(stats.productionArea),
        "Estimated mass", "%.2f kg".format(stats.productionMass)
    )

    val hours = stats.elapsed / 3600000.0

    MetricPair(
        "Glass sheets", stats.sheetCount.toString(),
        "Area per hour",
        "%.2f m²".format(
            if (hours > 0) stats.productionArea / hours else 0.0
        )
    )

    MetricPair(
        "Mass per hour",
        "%.2f kg".format(
            if (hours > 0) stats.productionMass / hours else 0.0
        ),
        "Total tonnes",
        "%.3f t".format(stats.productionMass / 1000)
    )

    Text("DATA QUALITY", color = Color(0xFF69D6A0))

    MetricPair(
        "Estimated time", formatDuration(stats.estimatedTime),
        "Unknown time",
        formatDuration(
            stats.durations.getValue(ActivityType.UNKNOWN)
        )
    )

    Text(
        "Waiting is the default state. Unmarked light " +
        "or auxiliary work may be included in waiting."
    )
}
