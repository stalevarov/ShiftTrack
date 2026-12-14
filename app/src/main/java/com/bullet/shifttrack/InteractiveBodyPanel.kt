package com.bullet.shifttrack

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.bullet.shifttrack.data.*
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.roundToInt

private data class Zone(val name:String,val points:List<Pair<Float,Float>>) {
    fun path()=Path().apply { moveTo(points.first().first,points.first().second); points.drop(1).forEach { lineTo(it.first,it.second) }; close() }
    fun hit(x:Float,y:Float):Boolean {
        var inside=false
        var j=points.lastIndex
        for(i in points.indices){ val (a,b)=points[i]; val (c,d)=points[j]; if((b>y)!=(d>y) && x<(c-a)*(y-b)/(d-b)+a) inside=!inside; j=i }
        return inside
    }
}
private fun zones(back:Boolean):List<Zone> = buildList {
    fun z(n:String,vararg p:Int){add(Zone(n,p.toList().chunked(2).map{it[0].toFloat() to it[1].toFloat()}))}
    z("Head",104,10,120,3,136,10,143,28,135,45,105,45,97,28)
    z("Neck",109,47,131,47,134,60,106,60)
    z(if(back) "Upper back" else "Chest",107,62,133,62,148,91,144,119,96,119,92,91)
    z(if(back) "Lower back" else "Abdomen",96,121,144,121,140,152,100,152)
    z(if(back) "Glutes" else "Hips",100,154,140,154,150,181,120,191,90,181)
    for(mirror in listOf(false,true)){
        val side=if(mirror==back) "Right" else "Left"
        fun limb(n:String,vararg p:Int){z("$side $n",*p.mapIndexed{i,v->if(mirror && i%2==0)240-v else v}.toIntArray())}
        limb("shoulder",106,61,88,63,74,70,72,85,92,92,106,81)
        limb("upper arm",72,87,91,94,82,132,63,127)
        limb("elbow",63,129,82,134,78,146,59,142)
        limb("forearm",59,144,78,148,66,186,48,181)
        limb("wrist",48,183,66,188,62,198,45,194)
        limb("hand",45,196,62,200,55,221,43,229,36,215)
        limb("thigh",90,183,119,193,114,238,88,238)
        limb("knee",88,240,114,240,111,255,89,255)
        limb(if(back) "calf" else "shin",89,257,111,257,106,301,91,301)
        limb("ankle",91,303,106,303,106,315,91,315)
        limb("foot",91,317,106,317,108,335,91,342,76,335)
    }
}
private fun bodyColor(v:Int?)=when(v){null->Color(0xFF344650);0->Color(0xFF52636D);in 1..3->Color(0xFF69D6A0);in 4..6->Color(0xFFE6B65C);in 7..8->Color(0xFFE58B60);else->Color(0xFFEF7777)}
private fun detail(c:PhysicalConditionEntity)=runCatching{JSONObject(c.note)}.getOrNull()
private fun scoresOf(c:PhysicalConditionEntity):Map<String,Int>{val r=detail(c)?.optJSONObject("regions")?:return mapOf("Lower back" to c.lowerBack,"Upper back" to c.upperBack);return r.keys().asSequence().filter{!r.isNull(it)}.associateWith{r.optInt(it).coerceIn(0,10)}}
@Composable
fun InteractiveBodyPanel(db:ShiftDatabase,shift:ShiftEntity){
    val dao=db.dao(); val scope=rememberCoroutineScope()
    val history by remember(shift.id){dao.observeCondition(shift.id)}.collectAsState(initial=emptyList())
    var showHistory by remember(shift.id){mutableStateOf(false)}
    var showRegionHistory by remember(shift.id){mutableStateOf(false)}
    var expandedRecord by remember(shift.id){mutableStateOf<Long?>(null)}
    var back by remember(shift.id){mutableStateOf(false)}
    var selected by remember(shift.id){mutableStateOf("Chest")}
    val scores=remember(shift.id){mutableStateMapOf<String,Int>()}
    var fatigue by remember(shift.id){mutableIntStateOf(0)}
    var note by remember(shift.id){mutableStateOf("")}
    var initialized by remember(shift.id){mutableStateOf(false)}
    var busy by remember(shift.id){mutableStateOf(false)}
    var message by remember(shift.id){mutableStateOf("")}
    var editing by remember(shift.id){mutableStateOf<PhysicalConditionEntity?>(null)}
    var deleting by remember(shift.id){mutableStateOf<PhysicalConditionEntity?>(null)}
    fun load(c:PhysicalConditionEntity){scores.clear();scores.putAll(scoresOf(c));fatigue=c.fatigue;note=detail(c)?.optString("note")?:c.note}
    LaunchedEffect(history){if(!initialized && history.isNotEmpty()){load(history.first());initialized=true}}
    Text("BODY MAP",style=MaterialTheme.typography.titleLarge)
    Text("Tap a region. Grey = not rated or zero; green 1–3; amber 4–6; orange 7–8; red 9–10.")
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){FilterChip(!back,{back=false;selected="Chest"},{Text("Front")});FilterChip(back,{back=true;selected="Lower back"},{Text("Back")})}
    val shapes=remember(back){zones(back)}
    Canvas(Modifier.fillMaxWidth().height(360.dp).pointerInput(back){detectTapGestures{p->val s=minOf(size.width/240f,size.height/350f);val x=(p.x-(size.width-240*s)/2)/s;val y=(p.y-(size.height-350*s)/2)/s;shapes.firstOrNull{it.hit(x,y)}?.let{selected=it.name;initialized=true}}}){
        val s=minOf(size.width/240f,size.height/350f)
        with(drawContext.canvas){save();translate((size.width-240*s)/2,(size.height-350*s)/2);scale(s,s)}
        shapes.forEach{z->drawPath(z.path(),bodyColor(scores[z.name]));drawPath(z.path(),if(selected==z.name)Color.White else Color(0xFF71838E),style=Stroke(if(selected==z.name)2f else .8f))}
        drawContext.canvas.restore()
    }
    Text("$selected: ${scores[selected]?.toString()?:"Not rated"}/10")
    Slider((scores[selected]?:0).toFloat(),{scores[selected]=it.roundToInt();initialized=true},valueRange=0f..10f,steps=9)
    Row{TextButton(onClick={scores[selected]=0;initialized=true}){Text("No discomfort")};TextButton(onClick={scores.remove(selected);initialized=true}){Text("Not rated")}}
    val affected = scores.filterValues{it>0}
    if(affected.isNotEmpty()) Text("${affected.size} affected areas · Peak ${affected.values.maxOrNull()}/10",style=MaterialTheme.typography.bodyMedium)
    Text("Fatigue: $fatigue/10");Slider(fatigue.toFloat(),{fatigue=it.roundToInt();initialized=true},valueRange=0f..10f,steps=9)
    OutlinedTextField(note,{note=it;initialized=true},label={Text("Condition note")},modifier=Modifier.fillMaxWidth())
    Button(enabled=!busy,onClick={busy=true;initialized=true;scope.launch{try{
        fun v(n:String)=scores[n]?:0
        fun peak(vararg keys:String)=scores.filterKeys{k->keys.any{k.contains(it,true)}}.values.maxOrNull()?:0
        val old=editing
        val item=PhysicalConditionEntity(id=old?.id?:0,shiftId=shift.id,timestamp=old?.timestamp?:minOf(System.currentTimeMillis(),shift.endTime?:Long.MAX_VALUE),fatigue=fatigue,lowerBack=v("Lower back"),upperBack=v("Upper back"),shoulders=peak("shoulder"),hands=peak("hand","wrist"),legs=peak("leg","thigh","knee","shin","calf"),feet=peak("foot","ankle"),note=JSONObject().put("format","body-v2").put("note",note).put("regions",JSONObject(scores.toMap())).toString())
        if(old==null)dao.insertCondition(item) else dao.updateBodyCondition(item)
        editing=null;message="Saved"
    }catch(e:Exception){message=e.message?:"Save failed"}finally{busy=false}}}){Text(if(editing==null)"Save check-in" else "Save changes")}
    TextButton(onClick={editing=null;scores.clear();fatigue=0;note="";initialized=true}){Text("Reset form")}
    if(message.isNotBlank()) Text(message)
    HorizontalDivider()
    TextButton(onClick={showHistory=!showHistory},modifier=Modifier.fillMaxWidth()){Text("Condition history (${history.size}) · ${if(showHistory) "Hide" else "Show"}")}
    if(showHistory) history.sortedByDescending{it.timestamp}.forEach{c->Card(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){
        Text("${clock(c.timestamp,"dd MMM HH:mm")} · Fatigue ${c.fatigue}/10")
        TextButton(onClick={expandedRecord=if(expandedRecord==c.id)null else c.id}){Text(if(expandedRecord==c.id) "Hide details" else "View details")}
        if(expandedRecord==c.id){
        scoresOf(c).filterValues{it>0}.forEach{(n,v)->Text("$n: $v/10")}
        if(detail(c)?.optJSONObject("regions")==null)Text("Legacy summary: shoulders ${c.shoulders}, hands ${c.hands}, legs ${c.legs}, feet ${c.feet}")
        Text(detail(c)?.optString("note")?:c.note)
        Row{TextButton(onClick={load(c);editing=c;initialized=true;message="Editing ${clock(c.timestamp)}"}){Text("Edit")};TextButton(onClick={deleting=c}){Text("Delete")}}
        }
    }}}
    TextButton(onClick={showRegionHistory=!showRegionHistory},modifier=Modifier.fillMaxWidth()){Text("$selected history · ${if(showRegionHistory) "Hide" else "Show"}")}
    if(showRegionHistory) history.sortedBy{it.timestamp}.forEach{c->scoresOf(c)[selected]?.let{v->Text("${clock(c.timestamp,"HH:mm")} · $v/10");LinearProgressIndicator(progress={v/10f},modifier=Modifier.fillMaxWidth())}}
    deleting?.let{c->AlertDialog(onDismissRequest={deleting=null},title={Text("Delete check-in?")},text={Text("This removes the selected condition record.")},confirmButton={TextButton(onClick={deleting=null;scope.launch{try{dao.deleteBodyCondition(c);if(editing?.id==c.id)editing=null}catch(e:Exception){message=e.message?:"Delete failed"}}}){Text("Delete")}},dismissButton={TextButton(onClick={deleting=null}){Text("Cancel")}})}
}

internal data class ReportBodyZone(val name:String,val points:List<Pair<Float,Float>>)
internal fun reportBodyZones(back:Boolean)=zones(back).map{ReportBodyZone(it.name,it.points)}
