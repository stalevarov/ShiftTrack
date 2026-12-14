package com.bullet.shifttrack.domain

import androidx.room.withTransaction
import com.bullet.shifttrack.data.*

enum class ActivityType(val label: String) {
    LOADING("Loading"),
    WAITING("Waiting"),
    AUXILIARY("Auxiliary work"),
    LIGHT_ACTIVITY("Light activity"),
    DOCUMENTATION("Documentation"),
    BREAK("Break"),
    UNKNOWN("Unknown")
}

class ShiftEngine(
    private val database: ShiftDatabase
) {
    private val dao = database.dao()

    suspend fun startShift(planStart: String? = null, planEnd: String? = null): Long =
        database.withTransaction {

            val active = dao.getActiveShift()

            if (active != null) {
                return@withTransaction active.id
            }

            val settings =
                dao.getSettings() ?: SettingsEntity()

            val now = System.currentTimeMillis()

            val id = dao.insertShift(
                ShiftEntity(
                    company = settings.company,
                    employeeId = settings.employeeId,
                    shiftName = settings.shiftName,
                    scheduledStart = planStart ?: settings.scheduledStart,
                    scheduledEnd = planEnd ?: settings.scheduledEnd,
                    startTime = now
                )
            )

            dao.insertEvent(
                EventEntity(
                    shiftId = id,
                    timestamp = now,
                    type = ActivityType.WAITING.name
                )
            )

            id
        }

    suspend fun setActivity(
        activity: ActivityType
    ) = database.withTransaction {

        val shift = dao.getActiveShift()
            ?: return@withTransaction

        val events = effectiveEvents(
            dao.getEvents(shift.id)
        )

        val previous = events.lastOrNull {
            ActivityType.entries.any { a ->
                a.name == it.type
            }
        }

        if (previous?.type == activity.name) {
            return@withTransaction
        }

        dao.insertEvent(
            EventEntity(
                shiftId = shift.id,
                type = activity.name
            )
        )
    }

    suspend fun toggleLoading() =
        database.withTransaction {

            val shift = dao.getActiveShift()
                ?: return@withTransaction

            val events = effectiveEvents(
                dao.getEvents(shift.id)
            )

            val last = events.lastOrNull {
                ActivityType.entries.any { a ->
                    a.name == it.type
                }
            }

            if (last?.type == ActivityType.BREAK.name) {
                return@withTransaction
            }

            val next =
                if (last?.type == ActivityType.LOADING.name)
                    ActivityType.WAITING
                else
                    ActivityType.LOADING

            dao.insertEvent(
                EventEntity(
                    shiftId = shift.id,
                    type = next.name
                )
            )
        }

    suspend fun addNote(text: String, timestamp: Long = System.currentTimeMillis()) =
        database.withTransaction {

            val shift = dao.getActiveShift()
                ?: return@withTransaction

            if (text.isBlank()) return@withTransaction

            dao.insertEvent(
                EventEntity(
                    shiftId = shift.id,
                    type = "NOTE",
                    timestamp = timestamp.coerceIn(shift.startTime, System.currentTimeMillis()),
                    note = text.trim()
                )
            )
        }

    suspend fun resetShift(asTest: Boolean = true) =
        database.withTransaction {
            val shift = dao.getActiveShift()
                ?: return@withTransaction

            val now = System.currentTimeMillis()

            dao.insertEvent(
                EventEntity(
                    shiftId = shift.id,
                    timestamp = now,
                    type = "RESET_SHIFT",
                    note = if (asTest) "Test session" else "Archived session"
                )
            )

            dao.updateShift(
                shift.copy(endTime = now, isTest = asTest)
            )
        }

    suspend fun saveCorrection(shiftId: Long, originalId: Long?, timestamp: Long, type: String, note: String) = database.withTransaction {
        val shift = requireNotNull(dao.getShift(shiftId))
        require(timestamp in shift.startTime..(shift.endTime ?: System.currentTimeMillis())) { "Time must be inside shift" }
        require(type == "NOTE" || ActivityType.entries.any { it.name == type })
        val events = effectiveEvents(dao.getEvents(shiftId))
        if (originalId != null) require(events.any { it.id == originalId && (it.type == "NOTE" || ActivityType.entries.any { a -> a.name == it.type }) }) { "Event changed; reopen editor" }
        require(type != "NOTE" || note.isNotBlank()) { "Enter a note" }
        dao.insertEvent(EventEntity(shiftId = shiftId, timestamp = timestamp, type = type, note = note.trim(), source = "MANUAL", replacesEventId = originalId))
    }

    suspend fun deleteEvent(shiftId: Long, eventId: Long) = database.withTransaction {
        val shift = requireNotNull(dao.getShift(shiftId))
        require(shift.deletedAt == null)
        val event = requireNotNull(effectiveEvents(dao.getEvents(shiftId)).find { it.id == eventId })
        require(event.type == "NOTE" || (shift.endTime != null && ActivityType.entries.any { it.name == event.type }))
        dao.insertEvent(EventEntity(shiftId = shiftId, type = "DELETE_EVENT", source = "MANUAL", replacesEventId = eventId))
    }

    suspend fun restoreDeletedEvent(shiftId: Long, markerId: Long) = database.withTransaction {
        val events = dao.getEvents(shiftId)
        require(events.any { it.id == markerId && it.type == "DELETE_EVENT" })
        require(events.none { it.type == "UNDO_CORRECTION" && it.replacesEventId == markerId })
        dao.insertEvent(EventEntity(shiftId = shiftId, type = "UNDO_CORRECTION", source = "MANUAL", replacesEventId = markerId))
    }

    suspend fun undoCorrection(shiftId: Long, eventId: Long) = database.withTransaction {
        val events = dao.getEvents(shiftId)
        val event = requireNotNull(effectiveEvents(events).find { it.id == eventId })
        require(event.source in listOf("MANUAL", "AI_APPROVED"))
        dao.insertEvent(EventEntity(shiftId = shiftId, type = "UNDO_CORRECTION", source = "MANUAL", replacesEventId = eventId))
    }

    suspend fun endShift() =
        database.withTransaction {

            val shift = dao.getActiveShift()
                ?: return@withTransaction

            val now = System.currentTimeMillis()

            dao.insertEvent(
                EventEntity(
                    shiftId = shift.id,
                    timestamp = now,
                    type = "END_SHIFT"
                )
            )

            dao.updateShift(
                shift.copy(endTime = now)
            )
        }
}

fun effectiveEvents(
    events: List<EventEntity>
): List<EventEntity> {

    val hidden = mutableSetOf<Long>()
    val undone = mutableSetOf<Long>()
    events.sortedByDescending { it.id }.forEach { event ->
        if (event.id !in undone) {
            event.replacesEventId?.let { target ->
                if (event.type == "UNDO_CORRECTION") undone.add(target)
                else hidden.add(target)
            }
        }
    }
    return events.filter { it.id !in hidden && it.id !in undone && it.type != "UNDO_CORRECTION" && it.type != "DELETE_EVENT" }
        .sortedWith(compareBy<EventEntity> { it.timestamp }.thenBy { it.id })
}
