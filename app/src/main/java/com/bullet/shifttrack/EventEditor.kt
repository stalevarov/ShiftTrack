package com.bullet.shifttrack

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bullet.shifttrack.data.*
import com.bullet.shifttrack.domain.*
import java.time.*
import java.time.format.DateTimeFormatter

@Composable
fun EventHistory(history: List<EventEntity>, busy: Boolean, onAdd: () -> Unit, onEdit: (EventEntity) -> Unit, onUndo: (EventEntity) -> Unit, allowActivityDelete: Boolean, onDelete: (EventEntity) -> Unit, onRestore: (EventEntity) -> Unit) {
    var audit by remember { mutableStateOf(false) }
    var undo by remember { mutableStateOf<EventEntity?>(null) }
    var deletion by remember { mutableStateOf<EventEntity?>(null) }
    val effective = effectiveEvents(history)
    val ids = effective.map { it.id }.toSet()
    OutlinedButton(onClick = onAdd, enabled = !busy) { Text("Add Event") }
    TextButton(onClick = { audit = !audit }) { Text(if (audit) "Hide audit trail" else "Show audit trail") }
    (if (audit) history else effective.filter { it.type != "NOTE" }).forEach { event ->
        HorizontalDivider()
        Text(clock(event.timestamp, "dd MMM HH:mm:ss") + " | " + event.type)
        if (event.note.isNotBlank()) Text(event.note)
        Text("#${event.id} | ${event.source}" + (event.replacesEventId?.let { " | replaces #$it" } ?: "") + if (event.id !in ids) " | inactive" else "")
        if (event.id in ids && (event.type == "NOTE" || ActivityType.entries.any { it.name == event.type })) {
            Row {
                TextButton(onClick = { onEdit(event) }, enabled = !busy) { Text("Edit") }
                if (allowActivityDelete || event.type == "NOTE") TextButton(onClick = { deletion = event }, enabled = !busy) { Text("Delete") }
                if (event.source in listOf("MANUAL", "AI_APPROVED")) TextButton(onClick = { undo = event }, enabled = !busy) { Text("Undo") }
            }
        }
    }
    val restored = history.filter { it.type == "UNDO_CORRECTION" }.map { it.replacesEventId }.toSet()
    history.filter { it.type == "DELETE_EVENT" && it.id !in restored }.forEach { marker ->
        val original = history.find { it.id == marker.replacesEventId }
        Text("Trash: ${original?.type ?: "Event"} #${marker.replacesEventId}")
        TextButton(enabled = !busy, onClick = { onRestore(marker) }) { Text("Restore Event") }
    }
    deletion?.let { event -> AlertDialog(onDismissRequest = { deletion = null }, title = { Text("Delete event?") }, text = { Text("This changes the timeline and statistics. You can restore the event.") }, confirmButton = { TextButton(onClick = { deletion = null; onDelete(event) }) { Text("Delete") } }, dismissButton = { TextButton(onClick = { deletion = null }) { Text("Cancel") } }) }
    undo?.let { event -> AlertDialog(onDismissRequest = { undo = null }, title = { Text("Undo correction?") }, text = { Text("The audit trail will be preserved.") }, confirmButton = { TextButton(onClick = { undo = null; onUndo(event) }) { Text("Undo") } }, dismissButton = { TextButton(onClick = { undo = null }) { Text("Cancel") } }) }
}

@Composable
fun EventEditor(shift: ShiftEntity, event: EventEntity?, busy: Boolean, onDismiss: () -> Unit, onSave: (Long, String, String) -> Unit) {
    val zone = java.time.ZoneId.systemDefault()
    val fmt = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(java.time.format.ResolverStyle.STRICT)
    val initial = event?.timestamp ?: shift.endTime ?: System.currentTimeMillis()
    fun render(t: Long) = Instant.ofEpochMilli(t).atZone(zone).format(fmt)
    var time by remember(shift.id, event?.id) { mutableStateOf(render(initial)) }
    var type by remember(shift.id, event?.id) { mutableStateOf(event?.type ?: "WAITING") }
    var note by remember(shift.id, event?.id) { mutableStateOf(event?.note ?: "") }
    val parsed = runCatching { LocalDateTime.parse(time, fmt).let { local -> val offsets = zone.rules.getValidOffsets(local); require(offsets.size == 1); local.toInstant(offsets.first()).toEpochMilli() } }.getOrNull()
    val timestamp = if (time == render(initial)) initial else parsed
    val valid = timestamp != null && timestamp in shift.startTime..(shift.endTime ?: System.currentTimeMillis()) && (type != "NOTE" || note.isNotBlank())
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (event == null) "Add Event" else "Edit Event") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (event != null) Text("Original: ${render(initial)}")
            OutlinedTextField(time, { time = it }, label = { Text("Date and time (Dublin)") }, singleLine = true)
            Text("YYYY-MM-DD HH:MM:SS")
            listOf(listOf(-30,-15,-10), listOf(-5,-1,1,5)).forEach { group -> Row { group.forEach { minutes -> TextButton(onClick = { time = render((timestamp ?: initial) + minutes * 60000L) }, contentPadding = PaddingValues(4.dp)) { Text("${if (minutes > 0) "+" else ""}$minutes m") } } } }
            (ActivityType.entries.map { it.name to it.label } + ("NOTE" to "Note")).forEach { (value,label) ->
                Row { RadioButton(selected = type == value, onClick = { type = value }); TextButton(onClick = { type = value }) { Text(label) } }
            }
            OutlinedTextField(note, { note = it }, label = { Text("Note / reason") })
            if (!valid) Text("Enter a valid time inside the shift and note text if needed.", color = MaterialTheme.colorScheme.error)
            Text("Original records are preserved.")
        }
    }, confirmButton = { TextButton(enabled = valid && !busy, onClick = { timestamp?.let { onSave(it,type,note) } }) { Text("Save") } }, dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } })
}
