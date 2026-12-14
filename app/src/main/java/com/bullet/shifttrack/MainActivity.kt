package com.bullet.shifttrack

import android.os.Bundle
import androidx.room.withTransaction
import android.content.Intent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.bullet.shifttrack.data.*
import com.bullet.shifttrack.domain.*
import com.bullet.shifttrack.ui.components.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

private val Green = Color(0xFF69D6A0)
private val Amber = Color(0xFFE6B65C)
private val Background = Color(0xFF101820)
private val Panel = Color(0xFF1C2833)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Diagnostics.log(this, "APP", "Started RC2")

        val database = ShiftDatabase.get(this)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Green,
                    secondary = Amber,
                    background = Background,
                    surface = Panel,
                    surfaceVariant = Panel
                )
            ) {
                ShiftTrackApp(database)
            }
        }
    }
}

fun clock(time: Long, pattern: String = "HH:mm:ss"): String =
    Instant.ofEpochMilli(time)
        .atZone(java.time.ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern(pattern, Locale.UK))

fun parseMinutes(value: String): Int {
    val time = LocalTime.parse(value)
    return time.hour * 60 + time.minute
}

@Composable
fun ShiftTrackApp(database: ShiftDatabase) {
    val dao = database.dao()
    val engine = remember { ShiftEngine(database) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val shiftsFlow = remember { dao.observeShifts() }
    val activeFlow = remember { dao.observeActiveShift() }
    val settingsFlow = remember { dao.observeSettings() }

    val shifts by shiftsFlow.collectAsState(initial = emptyList())
    val active by activeFlow.collectAsState(initial = null)
    val storedSettings by settingsFlow.collectAsState(initial = null)

    val settings = storedSettings ?: SettingsEntity()
    MotionController(active?.id)
    BatteryController(active?.id)

    var tab by remember { mutableIntStateOf(0) }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var productionShiftId by remember { mutableStateOf<Long?>(null) }
    var manualShiftId by remember { mutableStateOf<Long?>(null) }

    var now by remember {
        mutableLongStateOf(System.currentTimeMillis())
    }

    var dialog by remember { mutableStateOf("") }
    var ratingId by remember { mutableStateOf<Long?>(null) }
    ratingId?.let { id -> ShiftRatingDialog(id) { ratingId = null } }
    var resetAsTest by remember { mutableStateOf(true) }
    var showTests by remember { mutableStateOf(true) }
    var showTrash by remember { mutableStateOf(false) }
    var trashTarget by remember { mutableStateOf<ShiftEntity?>(null) }
    var purgeTarget by remember { mutableStateOf<ShiftEntity?>(null) }
    val trashFlow = remember { dao.observeTrash() }
    val trash by trashFlow.collectAsState(initial = emptyList())
    var editShift by remember { mutableStateOf<ShiftEntity?>(null) }
    var editEvent by remember { mutableStateOf<EventEntity?>(null) }
    var note by remember { mutableStateOf("") }
    var noteTime by remember { mutableLongStateOf(0L) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val productionSnackbar = remember { SnackbarHostState() }
    val productionView = androidx.compose.ui.platform.LocalView.current
    fun savedManual(id: Long) {
        productionView.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        scope.launch {
            if (productionSnackbar.showSnackbar("Production saved", actionLabel="Undo", duration=SnackbarDuration.Long)==SnackbarResult.ActionPerformed) {
                try { dao.deleteManualProduction(id) } catch(e: Exception) { error=e.message ?: "Undo failed" }
            }
        }
    }

    fun execute(action: suspend () -> Unit) {
        if (busy) return

        busy = true

        scope.launch {
            try {
                action()
            } catch (e: Exception) {
                Diagnostics.log(context, "ERROR", e.javaClass.simpleName)
                error = e.message ?: "Operation failed"
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    val displayedShift =
        if (tab == 1 && selectedId != null)
            shifts.firstOrNull { it.id == selectedId }
        else active

    val shiftId = displayedShift?.id ?: -1L

    val eventFlow = remember(shiftId) {
        dao.observeEvents(shiftId)
    }

    val productionFlow = remember(shiftId) {
        dao.observeProduction(shiftId)
    }

    val allEvents by eventFlow.collectAsState(initial = emptyList())
    val allProduction by productionFlow.collectAsState(initial = emptyList())

    val events = allEvents.filter { it.shiftId == shiftId }
    val production = allProduction.filter { it.shiftId == shiftId }

    val stats = displayedShift?.let {
        AnalyticsEngine.calculate(it, events, production, now)
    }

    val lastActivity = effectiveEvents(events).lastOrNull { event ->
        ActivityType.entries.any { it.name == event.type }
    }

    val state = ActivityType.entries.firstOrNull {
        it.name == lastActivity?.type
    } ?: ActivityType.WAITING

    androidx.activity.compose.BackHandler(enabled = tab == 2) { tab = 1 }

    Scaffold(
        containerColor = Background,
        snackbarHost = { SnackbarHost(productionSnackbar) },
        bottomBar = {
            NavigationBar(containerColor = Panel) {
                val names = listOf("Shift", "Analytics", "History", "Settings", "Production", "Reports")
                val icons = listOf(
                    Icons.Default.Timer,
                    Icons.Default.BarChart,
                    Icons.Default.History,
                    Icons.Default.Settings,
                    Icons.Default.Layers,
                    Icons.Default.Description
                )

                listOf(0, 1, 4, 5, 3).forEach { index ->
                    val name = names[index]
                    NavigationBarItem(
                        selected = tab == index || (tab == 2 && index == 1),
                        onClick = {
                            tab = index
                            selectedId = null
                        },
                        icon = {
                            Icon(icons[index], contentDescription = name)
                        },
                        label = { Text(name) }
                    )
                }
            }
        }
    ) { padding ->

        if (tab == 0) {

            CompactShiftScreen(
                modifier = Modifier.fillMaxSize().padding(padding),
                active = active,
                settings = settings,
                stats = stats,
                state = state,
                lastActivity = lastActivity,
                now = now,
                busy = busy,
                onStart = { start, end -> execute { engine.startShift(start, end) } },
                onToggle = { execute { engine.toggleLoading() } },
                onBreak = {
                    execute {
                        engine.setActivity(
                            if (state == ActivityType.BREAK)
                                ActivityType.WAITING
                            else ActivityType.BREAK
                        )
                    }
                },
                onNote = {
                    note = ""
                    noteTime = System.currentTimeMillis()
                    dialog = "note"
                },
                onGlass = { manualShiftId = active?.id; dialog = "quickArea" },
                onOther = { dialog = "activity" },
                onReset = {
                    resetAsTest = true
                    dialog = "reset"
                },
                onEnd = { dialog = "end" }
            )

        } else {

        key(tab) {
            Column(
                Modifier.fillMaxSize()
                    .padding(padding)
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("ShiftTrack",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold)

                when (tab) {
                    4 -> ProductionHome(database, shifts, active, productionShiftId,
                        onSelect = { productionShiftId = it },
                        onManual = { manualShiftId = it; dialog = "production" },
                        onAnalytics = { selectedId = it; tab = 1 })
                    1 -> {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Analytics", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { tab = 2 }) { Icon(Icons.Default.History, contentDescription = null); Text("History") }
                        }
                        if (selectedId != null) {
                            TextButton(onClick = { selectedId = null }) { Text("Current shift") }
                        }
                        PeriodOverview(database, shifts)
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "SHIFT ANALYTICS",
                                color = Green,
                                modifier = Modifier.weight(1f)
                            )

                            if (active != null && selectedId == null) {
                                IconButton(
                                    onClick = {
                                        resetAsTest = true
                                        dialog = "reset"
                                    },
                                    enabled = !busy
                                ) {
                                    Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = "Reset Shift"
                                    )
                                }
                            }
                        }

                        if (displayedShift == null || stats == null) {
                            Text("No active shift.")

                            MetricPair(
                                "Elapsed", "00:00:00",
                                "Physical work", "00:00:00"
                            )

                            MetricPair(
                                "Cycles", "0",
                                "Glass area", "0.00 m²"
                            )

                            OutlinedButton(
                                onClick = { tab = 2 },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Open History")
                            }
                        } else {
                            Text(
                                clock(displayedShift.startTime, "dd MMMM yyyy") +
                                " | Shift " + displayedShift.shiftName
                            )

                            if (displayedShift.isTest) {
                                Text("TEST SESSION", color = Amber)
                            }

                            AdvancedAnalytics(database, displayedShift, stats, production, shifts)

                        }
                    }

                    2 -> {
                        var filter by remember { mutableStateOf("Work") }
                        var detailId by remember { mutableStateOf<Long?>(null) }
                        val shift = shifts.firstOrNull { it.id == detailId }
                        androidx.activity.compose.BackHandler(enabled=shift!=null){detailId=null}
                        if(shift!=null){
                            Row(verticalAlignment=Alignment.CenterVertically){
                                TextButton(onClick={detailId=null}){Text("Back")}
                                Text("Shift details",style=MaterialTheme.typography.titleLarge)
                            }
                            Text(clock(shift.startTime,"dd MMMM yyyy"),style=MaterialTheme.typography.titleLarge)
                            Text("${clock(shift.startTime)} · ${shift.endTime?.let{clock(it)} ?: "Active"}")
                            val rows by remember(shift.id){dao.observeProduction(shift.id)}.collectAsState(initial=emptyList())
                            MetricPair("Duration",formatDuration((shift.endTime ?: now)-shift.startTime),"Area","%.1f m²".format(rows.sumOf{it.area}))
                            OutlinedButton(onClick={selectedId=shift.id;tab=1},modifier=Modifier.fillMaxWidth()){Text("Analytics")}
                            OutlinedButton(onClick={productionShiftId=shift.id;tab=4},modifier=Modifier.fillMaxWidth()){Text("Production")}
                            var actions by remember(shift.id){mutableStateOf(false)}
                            if(shift.endTime!=null){
                                Box { TextButton(onClick={actions=true}){Text("Manage shift ⋮")}
                                    DropdownMenu(expanded=actions,onDismissRequest={actions=false}){
                                        DropdownMenuItem(text={Text(if(shift.isTest) "Mark as Work" else "Mark as Test")},onClick={actions=false;execute{dao.setTestStatus(shift.id,!shift.isTest)}})
                                        DropdownMenuItem(text={Text("Move to Trash")},onClick={actions=false;trashTarget=shift})
                                    }
                                }
                            }
                            var expanded by remember(shift.id){mutableStateOf(false)}
                            TextButton(onClick={expanded=!expanded}){Text(if(expanded) "Hide activity timeline" else "Activity timeline")}
                            if(expanded){
                                val history by remember(shift.id){dao.observeEvents(shift.id)}.collectAsState(initial=emptyList())
                                EventHistory(
                                    history = history,
                                    busy = busy,
                                    onAdd = { editEvent = null; editShift = shift },
                                    onEdit = { editEvent = it; editShift = shift },
                                    onUndo = { event -> execute { engine.undoCorrection(shift.id, event.id) } },
                                    allowActivityDelete = shift.endTime != null,
                                    onDelete = { event -> execute { engine.deleteEvent(shift.id, event.id) } },
                                    onRestore = { event -> execute { engine.restoreDeletedEvent(shift.id, event.id) } }
                                )
                            }
                        }else{
                            TextButton(onClick = { tab = 1 }) { Text("Back to Analytics") }
                            Text("History",style=MaterialTheme.typography.titleLarge)
                            val work=shifts.filter{!it.isTest && it.endTime!=null}
                            MetricPair("Completed shifts",work.size.toString(),"Total time",formatDuration(work.sumOf{(it.endTime ?: it.startTime)-it.startTime}))
                            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                listOf("Work","All","Tests","Trash").forEach{f->FilterChip(selected=filter==f,onClick={filter=f},label={Text(f)})}
                            }
                            if(filter=="Trash"){
                                if(trash.isEmpty())Text("No deleted shifts")
                                trash.forEach{item->Card(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
                                    Text(clock(item.startTime,"dd MMM yyyy HH:mm"));TextButton(enabled=!busy,onClick={execute{dao.restoreShift(item.id)}}){Text("Restore")}
                                }}}
                                Text("Permanent deletion disabled until cross-store cleanup is verified",style=MaterialTheme.typography.bodySmall)
                            }else{
                                val visible=shifts.filter{filter=="All" || (filter=="Work" && !it.isTest) || (filter=="Tests" && it.isTest)}.sortedByDescending{it.startTime}
                                if(visible.isEmpty())Text("No shifts in this category")
                                visible.groupBy{clock(it.startTime,"MMMM yyyy")}.forEach{(month,items)->
                                    Text(month,style=MaterialTheme.typography.titleMedium)
                                    items.forEach{item->key(item.id){
                                        val rows by remember(item.id){dao.observeProduction(item.id)}.collectAsState(initial=emptyList())
                                        Card(Modifier.fillMaxWidth().clickable{detailId=item.id}){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                            Row(verticalAlignment=Alignment.CenterVertically){Text(clock(item.startTime,"EEE, dd MMM"),modifier=Modifier.weight(1f),fontWeight=FontWeight.Bold);Text("›")}
                                            Text("${clock(item.startTime,"HH:mm")} · ${item.endTime?.let{clock(it,"HH:mm")} ?: "Active"}",style=MaterialTheme.typography.bodySmall)
                                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(formatDuration((item.endTime ?: now)-item.startTime));Text("%.1f m²".format(rows.sumOf{it.area}));Text("${rows.sumOf{it.quantity}} sheets")}
                                            Text(if(item.isTest) "Test" else if(item.endTime==null) "Active" else "Completed",style=MaterialTheme.typography.bodySmall)
                                        }}
                                    }}
                                }
                            }
                        }
                    }

                    5 -> {
                        ReportExportPanel(database, selectedId)
                    }
                    3 -> {
                        SettingsHub(
                            database = database,
                            settings = settings,
                            onSave = { updated ->
                                execute {
                                    dao.saveSettings(updated)

                                    Toast.makeText(
                                        context,
                                        "Settings saved",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    }

    trashTarget?.let { target ->
        AlertDialog(onDismissRequest = { trashTarget = null }, title = { Text("Move shift to Trash?") }, text = { Text("All shift data will be hidden from statistics. You can restore it.") },
            confirmButton = { TextButton(enabled = !busy, onClick = { execute { require(dao.trashShift(target.id, System.currentTimeMillis()) == 1); if (selectedId == target.id) selectedId = null; if (productionShiftId == target.id) productionShiftId = null; trashTarget = null } }) { Text("Delete Shift") } },
            dismissButton = { TextButton(onClick = { trashTarget = null }) { Text("Cancel") } })
    }
    purgeTarget?.let { target ->
        AlertDialog(onDismissRequest = { purgeTarget = null }, title = { Text("Permanently delete shift?") }, text = { Text("This cannot be undone. Original photo files are retained.") },
            confirmButton = { TextButton(enabled = !busy, onClick = { execute { database.withTransaction {
                require(dao.purgeShift(target.id) == 1)
                dao.purgeProduction(target.id); dao.purgeReports(target.id); dao.purgeCondition(target.id); dao.purgeAnalysis(target.id)
            }; purgeTarget = null } }) { Text("Delete Permanently") } },
            dismissButton = { TextButton(onClick = { purgeTarget = null }) { Text("Cancel") } })
    }
    editShift?.let { target ->
        EventEditor(target, editEvent, busy,
            onDismiss = { if (!busy) editShift = null },
            onSave = { timestamp, type, text ->
                val original = editEvent
                execute {
                    engine.saveCorrection(target.id, original?.id, timestamp, type, text)
                    editShift = null
                }
            })
    }

    if (error.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { error = "" },
            title = { Text("Error") },
            text = { Text(error) },
            confirmButton = {
                TextButton(onClick = { error = "" }) {
                    Text("OK")
                }
            }
        )
    }

    when (dialog) {

        "reset" -> {
            AlertDialog(
                onDismissRequest = {
                    if (!busy) dialog = ""
                },
                title = { Text("Reset Current Shift?") },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "Save this session in History and reset all live counters."
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Save as test session",
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = resetAsTest,
                                onCheckedChange = { resetAsTest = it },
                                enabled = !busy
                            )
                        }

                        Text(
                            "No events, notes or production records will be deleted.",
                            fontSize = 12.sp
                        )
                    }
                },
                confirmButton = {
                    Button(
                        enabled = !busy && active != null,
                        onClick = {
                            execute {
                                active?.id?.let { MotionService.flushBeforeEnd(it) }
                                    engine.resetShift(resetAsTest)
                                selectedId = null
                                dialog = ""
                                tab = 0
                            }
                        }
                    ) {
                        Text("Save & Reset")
                    }
                },
                dismissButton = {
                    TextButton(
                        enabled = !busy,
                        onClick = { dialog = "" }
                    ) {
                        Text("Cancel")
                    }
                }
            )
        }

        "note" -> {
            AlertDialog(
                onDismissRequest = { dialog = "" },
                title = { Text("Add Note") },
                text = {
                    Column {
                        VoiceInput { text, time -> note = (note + " " + text).trim(); noteTime = time }
                        OutlinedTextField(note, { note = it }, label = { Text("Note") }, minLines = 4, modifier = Modifier.fillMaxWidth())
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = note.isNotBlank() && !busy,
                        onClick = {
                            val text = note
                            execute {
                                engine.addNote(text, noteTime)
                                dialog = ""
                            }
                        }
                    ) {
                        Text("Save Note")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { dialog = "" }) {
                        Text("Cancel")
                    }
                }
            )
        }

        "activity" -> {
            AlertDialog(
                onDismissRequest = { dialog = "" },
                title = { Text("Select Activity") },
                text = {
                    Column {
                        ActivityType.entries.forEach { type ->
                            TextButton(
                                enabled = !busy,
                                onClick = {
                                    execute {
                                        engine.setActivity(type)
                                        dialog = ""
                                    }
                                }
                            ) {
                                Text(
                                    type.label,
                                    color = ActivityColors.getValue(type)
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { dialog = "" }) {
                        Text("Cancel")
                    }
                }
            )
        }

        "end" -> {
            AlertDialog(
                onDismissRequest = { dialog = "" },
                title = { Text("End Shift?") },
                text = {
                    Text(
                        "All recorded data will remain in your shift history."
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            execute {
                                val finishedId = dao.getActiveShift()?.id
                                finishedId?.let { MotionService.flushBeforeEnd(it) }
                                engine.endShift()
                                dialog = ""
                                ratingId = finishedId
                            }
                        }
                    ) {
                        Text("End Shift")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { dialog = "" }) {
                        Text("Cancel")
                    }
                }
            )
        }

        "quickArea" -> {
            var value by remember { mutableStateOf("") }
            val area = value.replace(',', '.').toDoubleOrNull()
            AlertDialog(onDismissRequest={if(!busy) dialog=""},title={Text("Quick Production")},text={
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    NumberField("Area (m²)",value){value=it}
                    Text("Quantity and mass unknown. Review overlap with scanned reports.")
                    OutlinedButton(onClick={dialog="production"},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("Glass dimensions")}
                    OutlinedButton(onClick={productionShiftId=active?.id;dialog="";tab=4},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("Scan / Production history")}
                }
            },confirmButton={TextButton(enabled=!busy && area!=null && area.isFinite() && area>0,onClick={
                val id=active?.id
                if(id!=null && area!=null) execute {
                    val savedId = dao.insertProduction(ProductionEntity(shiftId=id,widthMm=0.0,heightMm=0.0,thicknessMm=0.0,quantity=0,handling="UNKNOWN",areaOverride=area))
                    dialog="";manualShiftId=null
                    savedManual(savedId)
                }
            }){Text("Add Area")}},dismissButton={TextButton(enabled=!busy,onClick={dialog="";manualShiftId=null}){Text("Cancel")}})
        }
        "productionMenu" -> {
            AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("Production") }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { dialog = "scanner" }, modifier = Modifier.fillMaxWidth()) { Text("Scan / Saved Reports") }
                    OutlinedButton(onClick = { dialog = "production" }, modifier = Modifier.fillMaxWidth()) { Text("Add Glass Manually") }
                }
            }, confirmButton = { TextButton(onClick = { dialog = "" }) { Text("Close") } })
        }
        "scanner" -> { active?.let { ProductionScanner(database, it) { dialog = "" } } }
        "production" -> {
            ProductionDialog(
                onDismiss = { dialog = ""; manualShiftId = null },
                onSave = { w, h, t, q, workers, handling, area ->
                    val id = manualShiftId ?: active?.id

                    if (id != null) {
                        execute {
                            val savedId = dao.insertProduction(
                                ProductionEntity(
                                    shiftId = id,
                                    widthMm = w,
                                    heightMm = h,
                                    thicknessMm = t,
                                    quantity = q,
                                    workers = workers,
                                    handling = handling,
                                    areaOverride = area
                                )
                            )
                            dialog = ""
                            savedManual(savedId)
                        }
                    }
                }
            )
        }
    }
}

@Composable
fun MetricPair(
    label1: String,
    value1: String,
    label2: String,
    value2: String
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Metric(label1, value1, Modifier.weight(1f))
        Metric(label2, value2, Modifier.weight(1f))
    }
}

@Composable
fun Metric(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Card(modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(label, fontSize = 12.sp, color = Color.LightGray)

            Text(
                value,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
