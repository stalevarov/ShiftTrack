package com.bullet.shifttrack

import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.bullet.shifttrack.data.*
import com.bullet.shifttrack.domain.*
import com.bullet.shifttrack.ui.components.ActivityColors
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

@Composable
fun NotesPanel(db: ShiftDatabase, shift: ShiftEntity, stats: ShiftStatistics) {
    val flow = remember(db, shift.id) { db.dao().observeEvents(shift.id) }
    val events by flow.collectAsState(initial = emptyList())
    val notes = remember(events) { effectiveEvents(events).filter { it.type == "NOTE" }.sortedBy { it.timestamp } }
    var selected by remember(shift.id) { mutableStateOf<Long?>(null) }
    var query by remember(shift.id) { mutableStateOf("") }
    var zoom by remember(shift.id) { mutableIntStateOf(1) }
    var page by remember(shift.id) { mutableIntStateOf(0) }
    var edit by remember(shift.id) { mutableStateOf<EventEntity?>(null) }
    var deletion by remember(shift.id) { mutableStateOf<EventEntity?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val engine = remember(db) { ShiftEngine(db) }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val visible = notes.filter { it.note.contains(query, ignoreCase = true) }
    val duration = stats.elapsed.coerceAtLeast(1L)
    val a = shift.startTime + duration * page / zoom
    val b = shift.startTime + duration * (page + 1) / zoom
    val span = (b-a).coerceAtLeast(1L)
    val dots = visible.filter { it.timestamp >= a && it.timestamp <= b }
    val chosen = visible.find { it.id == selected }
    fun choose(n: EventEntity) { selected = n.id; page = (((n.timestamp-shift.startTime).toDouble()/duration)*zoom).toInt().coerceIn(0,zoom-1) }
    fun perform(action: suspend () -> Unit) { busy=true; message=""; scope.launch { try { action() } catch(e: Exception) { message=e.message ?: "Operation failed" } finally { busy=false } } }
    val exportText = visible.joinToString("\n\n") { clock(it.timestamp,"dd MMM yyyy HH:mm:ss") + "\n" + it.note }
    var pendingExport by remember { mutableStateOf("") }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if(uri!=null) { val content=pendingExport; perform { withContext(Dispatchers.IO) { requireNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(content.toByteArray(Charsets.UTF_8)) } }; message="Notes exported" } }
    }
    MetricPair("Total notes",notes.size.toString(),"Shift duration",formatDuration(stats.elapsed))
    OutlinedTextField(query,{query=it},label={Text("Search notes")},singleLine=true,modifier=Modifier.fillMaxWidth())
    Text("SHIFT TIMELINE",style=MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) { listOf(1,2,4,8).forEach { z -> FilterChip(selected=zoom==z,onClick={zoom=z;page=0;chosen?.let{choose(it)}},label={Text(if(z==1) "Full" else "${z}x")}) } }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { TextButton(enabled=page>0,onClick={page--}){Text("Previous")}; TextButton(enabled=page<zoom-1,onClick={page++}){Text("Next")} }
    Canvas(Modifier.fillMaxWidth().height(80.dp).pointerInput(dots,a,b) { detectTapGestures { p -> dots.minByOrNull { abs((it.timestamp-a).toDouble()/span*size.width-p.x) }?.let { n -> if(abs((n.timestamp-a).toDouble()/span*size.width-p.x)<=36.dp.toPx()) choose(n) } } }) {
        fun x(t:Long)=((t-a).toDouble()/span*size.width).toFloat().coerceIn(0f,size.width)
        stats.intervals.filter { it.end>a && it.start<b }.forEach { i -> drawRect(ActivityColors[i.type] ?: Color.Gray,Offset(x(i.start),size.height*.58f),Size((x(i.end)-x(i.start)).coerceAtLeast(0f),size.height*.25f)) }
        dots.forEachIndexed { index,n -> val px=x(n.timestamp).coerceIn(7.dp.toPx(),(size.width-7.dp.toPx()).coerceAtLeast(7.dp.toPx())); val py=size.height*(.12f+.13f*(index%3)); val c=if(n.id==selected) Color.White else Color(0xFF83B7F5); drawLine(c,Offset(px,py),Offset(px,size.height*.58f),2.dp.toPx()); drawCircle(c,if(n.id==selected) 7.dp.toPx() else 4.dp.toPx(),Offset(px,py)) }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){(0..4).forEach{Text(clock(a+span*it/4,"HH:mm"),style=MaterialTheme.typography.labelSmall)}}
    ActivityType.entries.chunked(3).forEach { group -> Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){group.forEach { t -> Row(horizontalArrangement=Arrangement.spacedBy(3.dp)){Box(Modifier.size(9.dp).background(ActivityColors[t]?:Color.Gray));Text(t.name.lowercase().replace('_',' '),style=MaterialTheme.typography.labelSmall)} }} }
    chosen?.let { n ->
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text(clock(n.timestamp),style=MaterialTheme.typography.titleLarge)
            Text(n.note)
            val activity=stats.intervals.find { n.timestamp>=it.start && n.timestamp<it.end }
            Text("Activity: ${activity?.type?.name ?: "Unknown"}")
            Text("Since shift start: ${formatDuration(n.timestamp-shift.startTime)}")
            activity?.let { Text("Time in activity: ${formatDuration(n.timestamp-it.start)}") }
            Row { TextButton(onClick={clipboard.setText(AnnotatedString(n.note))}){Text("Copy")};TextButton(enabled=!busy,onClick={edit=n}){Text("Edit")};TextButton(enabled=!busy,onClick={deletion=n}){Text("Delete")} }
        } }
    }
    Row { OutlinedButton(enabled=visible.isNotEmpty()&&!busy,onClick={pendingExport=exportText;export.launch("ShiftTrack_Notes_${shift.id}.txt")}){Text("Export TXT")}; TextButton(enabled=visible.isNotEmpty(),onClick={clipboard.setText(AnnotatedString(exportText))}){Text("Copy all")} }
    Text("ALL NOTES (${visible.size})",style=MaterialTheme.typography.titleMedium)
    if(visible.isEmpty()) Text("No matching notes for this shift.")
    visible.forEach { n -> Card(Modifier.fillMaxWidth().clickable { choose(n) },colors=CardDefaults.cardColors(containerColor=if(n.id==selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant)) { Column(Modifier.padding(12.dp)){Text(clock(n.timestamp),color=MaterialTheme.colorScheme.primary);Text(n.note)} } }
    if(message.isNotBlank()) Text(message)
    edit?.let { n -> var text by remember(n.id){mutableStateOf(n.note)}; AlertDialog(onDismissRequest={edit=null},title={Text("Edit note")},text={OutlinedTextField(text,{text=it},label={Text("Note")})},confirmButton={TextButton(enabled=text.isNotBlank()&&!busy,onClick={edit=null;perform{engine.saveCorrection(shift.id,n.id,n.timestamp,"NOTE",text);selected=null}}){Text("Save")}},dismissButton={TextButton(onClick={edit=null}){Text("Cancel")}}) }
    deletion?.let { n -> AlertDialog(onDismissRequest={deletion=null},title={Text("Delete note?")},text={Text("The note will be removed from analytics. It can be restored in the event audit history.")},confirmButton={TextButton(enabled=!busy,onClick={deletion=null;perform{engine.deleteEvent(shift.id,n.id);selected=null}}){Text("Delete")}},dismissButton={TextButton(onClick={deletion=null}){Text("Cancel")}}) }
}
