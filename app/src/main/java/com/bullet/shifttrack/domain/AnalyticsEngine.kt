package com.bullet.shifttrack.domain

import com.bullet.shifttrack.data.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ActivityInterval(
    val type: ActivityType,
    val start: Long,
    val end: Long,
    val source: String
) {
    val duration: Long
        get() = (end - start).coerceAtLeast(0)
}

data class HourlyStats(
    val label: String,
    val start: Long,
    val end: Long,
    val durations: Map<ActivityType, Long>
)

data class ShiftStatistics(
    val elapsed: Long,
    val netTime: Long,
    val durations: Map<ActivityType, Long>,
    val physicalWork: Long,
    val totalActivity: Long,
    val completedCycles: Int,
    val averageLoading: Long,
    val averageWaiting: Long,
    val longestLoading: Long,
    val longestWaiting: Long,
    val medianLoading: Long,
    val medianWaiting: Long,
    val estimatedTime: Long,
    val intervals: List<ActivityInterval>,
    val hourly: List<HourlyStats>,
    val productionArea: Double,
    val productionMass: Double,
    val sheetCount: Int
)

object AnalyticsEngine {

    fun calculate(
        shift: ShiftEntity,
        events: List<EventEntity>,
        production: List<ProductionEntity> = emptyList(),
        now: Long = System.currentTimeMillis()
    ): ShiftStatistics {

        val end = (shift.endTime ?: now)
            .coerceAtLeast(shift.startTime)

        val elapsed = end - shift.startTime

        val states = effectiveEvents(events.filter { it.shiftId == shift.id })
            .filter { event ->
                event.timestamp in shift.startTime..end &&
                ActivityType.entries.any {
                    it.name == event.type
                }
            }

        val intervals = mutableListOf<ActivityInterval>()

        var previousTime = shift.startTime
        var previousType = ActivityType.UNKNOWN
        var previousSource = "UNKNOWN"

        states.forEach { event ->

            if (event.timestamp > previousTime) {
                intervals.add(
                    ActivityInterval(
                        previousType,
                        previousTime,
                        event.timestamp,
                        previousSource
                    )
                )
            }

            previousTime = event.timestamp
            previousType =
                ActivityType.valueOf(event.type)
            previousSource = event.source
        }

        if (end > previousTime) {
            intervals.add(
                ActivityInterval(
                    previousType,
                    previousTime,
                    end,
                    previousSource
                )
            )
        }

        val totals = ActivityType.entries.associateWith {
            type -> intervals
                .filter { it.type == type }
                .sumOf { it.duration }
        }

        val physical =
            totals.getValue(ActivityType.LOADING) +
            totals.getValue(ActivityType.AUXILIARY)

        val activity =
            physical +
            totals.getValue(ActivityType.LIGHT_ACTIVITY)

        val loading = intervals.filter {
            it.type == ActivityType.LOADING &&
            (it.end < end || shift.endTime != null)
        }.map { it.duration }

        val waiting = intervals.filter {
            it.type == ActivityType.WAITING &&
            (it.end < end || shift.endTime != null)
        }.map { it.duration }

        val cycles = intervals.zipWithNext().count {
            it.first.type == ActivityType.LOADING && it.second.type == ActivityType.WAITING
        }

        val hourly = mutableListOf<HourlyStats>()

        val zone = java.time.ZoneId.systemDefault()
        val formatter = DateTimeFormatter.ofPattern("HH:mm")

        var hourStart = shift.startTime

        while (hourStart < end) {

            val localTime = Instant
                .ofEpochMilli(hourStart)
                .atZone(zone)

            val nextHour = localTime
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
                .plusHours(1)
                .toInstant()
                .toEpochMilli()

            val hourEnd = minOf(nextHour, end)

            if (hourEnd <= hourStart) break

            val hourTotals =
                ActivityType.entries.associateWith { type ->

                    intervals
                        .filter { it.type == type }
                        .sumOf { interval ->
                            (
                                minOf(interval.end, hourEnd) -
                                maxOf(interval.start, hourStart)
                            ).coerceAtLeast(0)
                        }
                }

            hourly.add(
                HourlyStats(
                    label = localTime.format(formatter),
                    start = hourStart,
                    end = hourEnd,
                    durations = hourTotals
                )
            )

            hourStart = hourEnd
        }

        return ShiftStatistics(
            elapsed = elapsed,
            netTime = elapsed -
                totals.getValue(ActivityType.BREAK),
            durations = totals,
            physicalWork = physical,
            totalActivity = activity,
            completedCycles = cycles,
            averageLoading = average(loading),
            averageWaiting = average(waiting),
            longestLoading = loading.maxOrNull() ?: 0,
            longestWaiting = waiting.maxOrNull() ?: 0,
            medianLoading = median(loading),
            medianWaiting = median(waiting),
            estimatedTime = intervals
                .filter {
                    it.source != "RECORDED" &&
                    it.type != ActivityType.UNKNOWN
                }
                .sumOf { it.duration },
            intervals = intervals,
            hourly = hourly,
            productionArea = production.filter { it.shiftId == shift.id }.sumOf { it.area.takeIf { a -> a.isFinite() && a >= 0 } ?: 0.0 },
            productionMass = production.filter { it.shiftId == shift.id && it.thicknessMm > 0 }.sumOf { it.mass.takeIf { m -> m.isFinite() && m >= 0 } ?: 0.0 },
            sheetCount = production.filter { it.shiftId == shift.id }.sumOf { it.quantity.coerceAtLeast(0) }
        )
    }

    private fun average(values: List<Long>): Long {
        return if (values.isEmpty()) 0
        else values.average().toLong()
    }

    private fun median(values: List<Long>): Long {
        if (values.isEmpty()) return 0
        val sorted = values.sorted()
        val middle = sorted.size / 2

        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2
        } else {
            sorted[middle]
        }
    }
}

fun formatDuration(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000

    return String.format(
        Locale.UK,
        "%02d:%02d:%02d",
        seconds / 3600,
        seconds / 60 % 60,
        seconds % 60
    )
}
