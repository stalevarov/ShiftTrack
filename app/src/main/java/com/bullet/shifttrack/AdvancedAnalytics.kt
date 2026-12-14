package com.bullet.shifttrack

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.bullet.shifttrack.data.*
import com.bullet.shifttrack.domain.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import kotlin.math.roundToInt

@Composable
fun VoiceInput(onText: (String, Long) -> Unit) {
    var language by remember { mutableStateOf("ru-RU") }
    var started by remember { mutableLongStateOf(0L) }
    var message by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) onText(text, started) else message = "No speech recognised"
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("RU" to "ru-RU", "UA" to "uk-UA", "EN" to "en-IE").forEach { (label, code) ->
            FilterChip(selected = language == code, onClick = { language = code }, label = { Text(label) })
        }
    }
    OutlinedButton(onClick = {
        started = System.currentTimeMillis(); message = ""
        try { launcher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, language).putExtra(RecognizerIntent.EXTRA_PROMPT, "Dictate note")) }
        catch (e: Exception) { message = "Speech service unavailable. Use keyboard dictation." }
    }) { Text("Voice Note") }
    if (message.isNotBlank()) Text(message)
}

private val green = Color(0xFF69D6A0)
private fun physical(i: ActivityInterval) = i.type == ActivityType.LOADING || i.type == ActivityType.AUXILIARY
private fun overlap(i: ActivityInterval, a: Long, b: Long) = (minOf(i.end,b)-maxOf(i.start,a)).coerceAtLeast(0L)
private fun ratio(s: ShiftStatistics) = if(s.netTime>0) 100.0*s.physicalWork/s.netTime else 0.0

@Composable
fun AdvancedAnalytics(db: ShiftDatabase, shift: ShiftEntity, stats: ShiftStatistics, production: List<ProductionEntity>, shifts: List<ShiftEntity>) {
    var page by remember(shift.id) { mutableIntStateOf(0) }
    ScrollableTabRow(selectedTabIndex = page, edgePadding = 0.dp) {
        listOf("Overview", "Production", "Workload", "Motion", "Body", "Notes", "Rating", "Correlation", "Trends", "Battery").forEachIndexed { i, label -> Tab(selected = page == i, onClick = { page = i }, text = { Text(label) }) }
    }
    when(page) {
        0 -> { Text("Scheduled: ${shift.scheduledStart} – ${shift.scheduledEnd} · Actual: ${clock(shift.startTime)} – ${shift.endTime?.let { clock(it) } ?: "In progress"}"); AnalyticsScreen(stats) }
        1 -> { var scanner by remember { mutableStateOf(false) }; OutlinedButton(onClick = { scanner = true }) { Text("Production Reports") }; if (scanner) ProductionScanner(db, shift) { scanner = false }; ProductionPanel(stats, production) }
        2 -> WorkloadPanel(stats, shift)
        3 -> com.bullet.shifttrack.MotionPanel(shift, stats)
        4 -> InteractiveBodyPanel(db, shift)
        5 -> NotesPanel(db, shift, stats)
        6 -> RatingPanel(shift, shifts)
        7 -> CorrelationPanel(db, shift, stats, production)
        8 -> TrendsPanel(db, shifts)
        9 -> BatteryPanel(shift)
    }
}

@Composable
private fun WorkloadPanel(s: ShiftStatistics, shift: ShiftEntity) {
    var window by remember { mutableIntStateOf(15) }
    val end = shift.startTime + s.elapsed
    val cells = remember(s.intervals, window) {
        val count = ((s.elapsed+299999)/300000).coerceAtMost(2016).toInt()
        (0 until count).map { n ->
            val a = shift.startTime+n*300000L; val b = minOf(end,a+300000L)
            val work = s.intervals.filter(::physical).sumOf { overlap(it,a,b) }
            val br = s.intervals.filter { it.type == ActivityType.BREAK }.sumOf { overlap(it,a,b) }
            val unknown = s.intervals.filter { it.type == ActivityType.UNKNOWN }.sumOf { overlap(it,a,b) }
            Triple(work.toFloat()/(b-a).coerceAtLeast(1),br==b-a,unknown>0)
        }
    }
    Text("5-MINUTE HEATMAP")
    cells.chunked(12).forEachIndexed { index, row ->
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(clock(shift.startTime+index*3600000L,"HH:mm"), modifier=Modifier.width(48.dp))
            row.forEach { (r,br,unknown) -> Box(Modifier.weight(1f).height(18.dp).background(if(br) Color.Gray else if(unknown) Color(0xFFEF7777) else green.copy(alpha=0.12f+0.88f*r),RoundedCornerShape(2.dp))) }
            repeat(12-row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    Text("Green: physical time · Grey: break · Red: unknown")
    Row { listOf(5,15,30).forEach { n -> FilterChip(selected=window==n,onClick={window=n},label={Text("$n min")}) } }
    val values = remember(s.intervals,window) { cells.indices.map { n ->
        val b=minOf(end,shift.startTime+(n+1)*300000L); val a=maxOf(shift.startTime,b-window*60000L)
        s.intervals.filter(::physical).sumOf { overlap(it,a,b) }.toFloat()/(b-a).coerceAtLeast(1)
    } }
    Canvas(Modifier.fillMaxWidth().height(130.dp)) {
        for (i in 0..4) drawLine(Color.Gray.copy(alpha=.3f),Offset(0f,size.height*i/4),Offset(size.width,size.height*i/4))
        values.zipWithNext().forEachIndexed { i,(a,b) -> val dx=size.width/(values.size-1).coerceAtLeast(1); drawLine(green,Offset(i*dx,size.height*(1-a)),Offset((i+1)*dx,size.height*(1-b)),3f) }
    }
    var run=0L; var longest=0L
    s.intervals.forEach { if(physical(it)) { run+=it.duration; longest=maxOf(longest,run) } else run=0L }
    MetricPair("Peak sampled intensity", "%.0f%%".format((values.maxOrNull()?:0f)*100),"Longest physical run",formatDuration(longest))
    MetricPair("Average waiting",formatDuration(s.averageWaiting),"Longest waiting",formatDuration(s.longestWaiting))
    Text("LOADING DURATION DISTRIBUTION")
    val loading=s.intervals.filter { it.type==ActivityType.LOADING && (shift.endTime!=null || it.end<end) }
    val bins=listOf(1,2,3,5,10,20,Int.MAX_VALUE)
    bins.forEachIndexed { i, upper ->
        val lower=if(i==0) 0 else bins[i-1]
        val count=loading.count { it.duration>=lower*60000L && (upper==Int.MAX_VALUE || it.duration<upper*60000L) }
        Text("${lower}–${if(upper==Int.MAX_VALUE) "more" else upper.toString()} min: $count")
        LinearProgressIndicator(progress={count.toFloat()/loading.size.coerceAtLeast(1)},modifier=Modifier.fillMaxWidth())
    }
    Text("Time-based intensity, not force, exertion or medical risk. Waiting may include light work.")
}

@Composable
private fun ProductionPanel(s: ShiftStatistics, items: List<ProductionEntity>) {
    val manual=items.filter { it.handling=="MANUAL" }; val crane=items.filter { it.handling=="CRANE" }
    MetricPair("Manual glass mass","%.1f kg".format(manual.sumOf{it.mass}),"Crane glass mass","%.1f kg".format(crane.sumOf{it.mass}))
    MetricPair("Heaviest sheet","%.1f kg".format(items.maxOfOrNull{it.mass/it.quantity.coerceAtLeast(1)}?:0.0),"Mean sheet mass","%.1f kg".format(s.productionMass/s.sheetCount.coerceAtLeast(1)))
    MetricPair("Manual nominal share","%.1f kg".format(manual.sumOf{it.mass/it.workers.coerceAtLeast(1)}),"Mass / elapsed hour","%.1f kg".format(if(s.elapsed>0) s.productionMass*3600000/s.elapsed else 0.0))
    Text("Nominal share assumes equal distribution. Recorded glass mass is not cumulative lifting load. Repeat moves are not measured.")
    s.hourly.forEach { h -> Text("${h.label}: %.1f kg recorded".format(items.filter{it.reportId == null && it.timestamp>=h.start && it.timestamp<h.end}.sumOf{it.mass})) }
}

private val regions=listOf("Left shoulder","Right shoulder","Upper back","Lower back","Left hand","Right hand","Left leg","Right leg","Left foot","Right foot")
@Composable
private fun BodyPanel(db: ShiftDatabase, shift: ShiftEntity) {
    val scope=rememberCoroutineScope(); val dao=db.dao()
    val history by remember(shift.id){dao.observeCondition(shift.id)}.collectAsState(initial=emptyList())
    var fatigue by remember(shift.id){mutableIntStateOf(0)}
    val scores=remember(shift.id){mutableStateMapOf<String,Int>()}
    var note by remember(shift.id){mutableStateOf("")}; var busy by remember{mutableStateOf(false)}; var message by remember{mutableStateOf("")}
    Text("BODY CHECK-IN · 0 = none, 10 = severe")
    Text("Fatigue: $fatigue/10"); Slider(value=fatigue.toFloat(),onValueChange={fatigue=it.roundToInt()},valueRange=0f..10f,steps=9)
    regions.forEach { r -> val v=scores[r]?:0; Text("$r: $v/10"); Slider(value=v.toFloat(),onValueChange={scores[r]=it.roundToInt()},valueRange=0f..10f,steps=9) }
    OutlinedTextField(note,{note=it},label={Text("Condition note")})
    Button(enabled=!busy,onClick={busy=true;scope.launch { try {
        fun v(r:String)=scores[r]?:0
        val detail=JSONObject().put("format","body-v1").put("note",note).put("regions",JSONObject(regions.associateWith{v(it)}))
        dao.insertCondition(PhysicalConditionEntity(shiftId=shift.id,fatigue=fatigue,lowerBack=v("Lower back"),upperBack=v("Upper back"),shoulders=maxOf(v("Left shoulder"),v("Right shoulder")),hands=maxOf(v("Left hand"),v("Right hand")),legs=maxOf(v("Left leg"),v("Right leg")),feet=maxOf(v("Left foot"),v("Right foot")),note=detail.toString()));message="Saved"
    } catch(e:Exception){message=e.message?:"Save failed"} finally{busy=false} }}){Text("Save check-in")}
    Text(message)
    Text("FATIGUE HISTORY")
    history.take(30).reversed().forEach { c -> Text("${clock(c.timestamp,"dd MMM HH:mm")} · ${c.fatigue}/10"); LinearProgressIndicator(progress={c.fatigue.coerceIn(0,10)/10f},modifier=Modifier.fillMaxWidth()) }
}

@Composable
private fun TrendsPanel(db: ShiftDatabase, shifts: List<ShiftEntity>) {
    var days by remember { mutableIntStateOf(7) }
    var rows by remember { mutableStateOf<List<Pair<ShiftEntity,ShiftStatistics>>>(emptyList()) }
    var message by remember { mutableStateOf("") }
    Row { listOf(7,30).forEach { d -> FilterChip(selected=days==d,onClick={days=d},label={Text("$d days")}) } }
    LaunchedEffect(days,shifts) {
        message="Loading…"; rows=emptyList()
        try { val dao=db.dao(); val cutoff=System.currentTimeMillis()-days*86400000L
            rows=shifts.filter{!it.isTest && it.endTime!=null && it.startTime>=cutoff}.map { sh -> sh to AnalyticsEngine.calculate(sh,dao.getEvents(sh.id),dao.observeProduction(sh.id).first()) };message=if(rows.isEmpty()) "No completed work shifts" else ""
        } catch(e:Exception){message=e.message?:"Unable to load"}
    }
    Text(message)
    val net=rows.sumOf{it.second.netTime}; val work=rows.sumOf{it.second.physicalWork}
    MetricPair("Work shifts",rows.size.toString(),"Weighted physical ratio","%.1f%%".format(if(net>0)100.0*work/net else 0.0))
    MetricPair("Total area","%.2f m²".format(rows.sumOf{it.second.productionArea}),"Total mass","%.2f kg".format(rows.sumOf{it.second.productionMass}))
    rows.forEach { (sh,s) -> Text("${clock(sh.startTime,"dd MMM HH:mm")} · %.1f%%".format(ratio(s)));LinearProgressIndicator(progress={(ratio(s)/100).toFloat().coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth()) }
    Text("Completed work shifts only. Reopen this tab after editing historical records.")
}
