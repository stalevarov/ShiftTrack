package com.bullet.shifttrack

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bullet.shifttrack.data.*
import com.bullet.shifttrack.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import android.database.sqlite.SQLiteDatabase
import kotlin.math.roundToInt

private val ratingNames=listOf("Physical workload","Mental stress","Physical fatigue","Work organization","Overall satisfaction")
private val ratingHints=listOf("How demanding was the work?","How much pressure did you feel?","How tired was your body?","How well was work organized?","How satisfied are you with the shift?")
private fun ratingJson(raw:String?)=runCatching{JSONObject(raw ?: "{}")}.getOrElse{JSONObject()}
@Composable
fun ShiftRatingDialog(id:Long,close:()->Unit){
 val prefs=LocalContext.current.getSharedPreferences("shift_ratings",0)
 val old=remember(id){ratingJson(prefs.getString(id.toString(),null))}
 val scores=remember(id){mutableStateListOf<Int?>().apply{repeat(5){add(if(old.has("r$it"))old.optInt("r$it").coerceIn(0,10) else null)}}}
 var comment by remember(id){mutableStateOf(old.optString("comment"))}
 var error by remember{mutableStateOf("")}
 AlertDialog(onDismissRequest=close,title={Text("Shift rating")},text={Column(Modifier.verticalScroll(rememberScrollState())){
 ratingNames.forEachIndexed{i,name->Text("$name: ${scores[i]?.toString() ?: "Not rated"}");Text(ratingHints[i],style=MaterialTheme.typography.bodySmall);Slider(value=(scores[i]?:5).toFloat(),onValueChange={scores[i]=it.roundToInt()},valueRange=0f..10f,steps=9);Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(if(i<3)"None" else "Poor");TextButton(onClick={scores[i]=5}){Text("5")};Text(if(i<3)"Extreme" else "Excellent")}}
 OutlinedTextField(comment,{comment=it},label={Text("Optional comment")});Text(error)
 }},confirmButton={TextButton(enabled=scores.all{it!=null},onClick={val j=JSONObject().put("comment",comment);scores.forEachIndexed{i,v->j.put("r$i",v)};if(prefs.edit().putString(id.toString(),j.toString()).commit())close() else error="Save failed"}){Text("Save & Finish")}},dismissButton={TextButton(onClick=close){Text("Skip for now")}})
}
internal fun ratingValue(j:JSONObject,i:Int):Int? = j.optString("r$i").toIntOrNull()?.takeIf{it in 0..10}
internal fun ratingTint(i:Int,v:Int):Long {
 val positive=if(i<3)10-v else v
 return if(positive>=7)0xFF69D6A0 else if(positive>=4)0xFFE6B65C else 0xFFEF7777
}
internal fun ratingProfile(j:JSONObject):List<Int>? {
 val values=(0..4).map{ratingValue(j,it) ?: return null}
 return values.mapIndexed{i,v->if(i<3)10-v else v}
}
@Composable
fun RatingPanel(shift:ShiftEntity,shifts:List<ShiftEntity>){
 val prefs=LocalContext.current.getSharedPreferences("shift_ratings",0)
 var edit by remember(shift.id){mutableStateOf(false)}
 var rev by remember{mutableIntStateOf(0)}
 var days by remember{mutableIntStateOf(30)}
 val j=remember(shift.id,rev){ratingJson(prefs.getString(shift.id.toString(),null))}
 if(shift.endTime==null){Text("Rating available after shift completion");return}
 val history=remember(shifts,rev,days,shift.id){shifts.filter{!it.isTest && it.deletedAt==null && it.endTime!=null && (days==0 || it.startTime>=System.currentTimeMillis()-days*86400000L)}.sortedBy{it.startTime}.map{it to ratingJson(prefs.getString(it.id.toString(),null))}.filter{(_,a)->(0..4).any{ratingValue(a,it)!=null}}}
 Text("Shift rating",style=MaterialTheme.typography.titleLarge)
 if((0..4).none{ratingValue(j,it)!=null}) Text("Not rated yet")
 listOf(4,0,1,2,3).forEach{i->
  val v=ratingValue(j,i)
  val tint=v?.let{androidx.compose.ui.graphics.Color(ratingTint(i,it))}?:MaterialTheme.colorScheme.onSurfaceVariant
  Card(Modifier.fillMaxWidth()){
   Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(ratingNames[i],modifier=Modifier.weight(1f));Text(v?.let{"$it/10"}?:"Not rated",color=tint,style=MaterialTheme.typography.headlineSmall)}
    if(v!=null) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)){
     repeat(10){k->Box(Modifier.weight(1f).height(8.dp).background(if(k<v)tint else MaterialTheme.colorScheme.surfaceVariant,androidx.compose.foundation.shape.RoundedCornerShape(3.dp)))}
    }
    val previous=history.filter{it.first.startTime<shift.startTime}.mapNotNull{ratingValue(it.second,i)}
    if(previous.isNotEmpty()) Text("Previous rated shifts: %.1f/10 (n=%d)".format(previous.average(),previous.size),style=MaterialTheme.typography.bodySmall)
   }
  }
 }
 ratingProfile(j)?.let{values->
  Text("Shift experience profile",style=MaterialTheme.typography.titleMedium)
  androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(220.dp)){
   val r=size.minDimension*0.42f;val center=androidx.compose.ui.geometry.Offset(size.width/2,size.height/2)
   fun point(i:Int,f:Float):androidx.compose.ui.geometry.Offset {val a=i*2*Math.PI/5-Math.PI/2;return center+androidx.compose.ui.geometry.Offset((kotlin.math.cos(a)*r*f).toFloat(),(kotlin.math.sin(a)*r*f).toFloat())}
   fun polygon(f:(Int)->Float)=androidx.compose.ui.graphics.Path().apply{repeat(5){i->val p=point(i,f(i));if(i==0)moveTo(p.x,p.y)else lineTo(p.x,p.y)};close()}
   repeat(5){k->drawPath(polygon{(k+1)/5f},androidx.compose.ui.graphics.Color(0xFF526373),style=androidx.compose.ui.graphics.drawscope.Stroke(1f))}
   val p=polygon{values[it]/10f};drawPath(p,androidx.compose.ui.graphics.Color(0x3369D6A0));drawPath(p,androidx.compose.ui.graphics.Color(0xFF69D6A0),style=androidx.compose.ui.graphics.drawscope.Stroke(3f))
  }
  Text("Clockwise from top: workload comfort, mental comfort, energy, organization, satisfaction.",style=MaterialTheme.typography.bodySmall)
  Text("First three axes = 10 minus original rating; higher is better.",style=MaterialTheme.typography.bodySmall)
 }
 if(j.optString("comment").isNotBlank()) Text(j.optString("comment"))
 Button(onClick={edit=true}){Text("Add / edit rating")}
 if(edit)ShiftRatingDialog(shift.id){edit=false;rev++}
 Text("Rating trends",style=MaterialTheme.typography.titleLarge)
 Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf(7,30,0).forEach{d->FilterChip(selected=days==d,onClick={days=d},label={Text(if(d==0)"All time" else "$d days")})}}
 if(history.isEmpty()) Text("No ratings in this period")
 ratingNames.forEachIndexed{i,n->
  val points=history.mapNotNull{(s,a)->ratingValue(a,i)?.let{s.startTime to it}}
  if(points.isNotEmpty()){
   Text("$n · %.1f/10 average · n=%d".format(points.map{it.second}.average(),points.size))
   androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(90.dp)){
    val span=(points.last().first-points.first().first).coerceAtLeast(1L)
    fun p(v:Pair<Long,Int>)=androidx.compose.ui.geometry.Offset(8f+(size.width-16f)*(v.first-points.first().first).toFloat()/span.toFloat(),8f+(size.height-16f)*(10-v.second)/10f)
    repeat(3){k->val y=8f+(size.height-16f)*k/2;drawLine(androidx.compose.ui.graphics.Color(0xFF526373),androidx.compose.ui.geometry.Offset(0f,y),androidx.compose.ui.geometry.Offset(size.width,y))}
    points.zipWithNext().forEach{(a,b)->drawLine(androidx.compose.ui.graphics.Color(0xFF79B8F3),p(a),p(b),2f)}
    points.forEach{drawCircle(androidx.compose.ui.graphics.Color(0xFF79B8F3),4f,p(it))}
   }
   Text("${clock(points.first().first,"dd MMM")} – ${clock(points.last().first,"dd MMM")} · scale 0–10",style=MaterialTheme.typography.bodySmall)
  }
 }
}
private data class CrossMotion(val start:Long,val end:Long,val rms:Double?)
private data class CrossBattery(val time:Long,val level:Int)
@Composable
fun CorrelationPanel(db:ShiftDatabase,shift:ShiftEntity,stats:ShiftStatistics,production:List<ProductionEntity>){
 val context=LocalContext.current;val dao=db.dao()
 val events by remember(shift.id){dao.observeEvents(shift.id)}.collectAsState(initial=emptyList())
 val body by remember(shift.id){dao.observeCondition(shift.id)}.collectAsState(initial=emptyList())
 var motion by remember(shift.id){mutableStateOf(emptyList<CrossMotion>())};var battery by remember(shift.id){mutableStateOf(emptyList<CrossBattery>())};var error by remember(shift.id){mutableStateOf("")}
 LaunchedEffect(shift.id,shift.endTime){do{try{val data=withContext(Dispatchers.IO){
 val m=context.getDatabasePath("motion.db");val b=context.getDatabasePath("battery.db")
 val ms=if(!m.exists())emptyList() else SQLiteDatabase.openDatabase(m.path,null,SQLiteDatabase.OPEN_READONLY).use{d->d.rawQuery("SELECT start,end,rms FROM samples WHERE shift=? ORDER BY start",arrayOf(shift.id.toString())).use{q->buildList{while(q.moveToNext())add(CrossMotion(q.getLong(0),q.getLong(1),if(q.isNull(2))null else q.getDouble(2)))}}}
 val bs=if(!b.exists())emptyList() else SQLiteDatabase.openDatabase(b.path,null,SQLiteDatabase.OPEN_READONLY).use{d->d.rawQuery("SELECT time,level FROM battery WHERE shift=? ORDER BY time",arrayOf(shift.id.toString())).use{q->buildList{while(q.moveToNext())add(CrossBattery(q.getLong(0),q.getInt(1)))}}};ms to bs};motion=data.first;battery=data.second;error=""}catch(e:CancellationException){throw e}catch(e:Exception){error="Telemetry read failed: ${e.message}"};if(shift.endTime==null)delay(30000)}while(shift.endTime==null)}
 val duration=stats.elapsed.coerceAtLeast(1L);var fraction by remember(shift.id){mutableFloatStateOf(0f)};val t=shift.startTime+(duration*fraction).toLong().coerceAtMost(duration-1)
 Text("Correlation",style=MaterialTheme.typography.titleLarge)
 MetricPair("Recorded area","%.1f m²".format(stats.productionArea),"Recorded sheets",stats.sheetCount.toString())
 MetricPair("Physical work",formatDuration(stats.physicalWork),"Known estimated mass","%.1f kg".format(stats.productionMass))
 val unknownMass=production.count{it.area>0 && (!it.thicknessMm.isFinite() || it.thicknessMm<=0)}
 if(unknownMass>0) Text("Mass unavailable for $unknownMass rows; total is partial.",color=MaterialTheme.colorScheme.secondary)
 Text("Shift timeline",style=MaterialTheme.typography.titleMedium)
 androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(100.dp)){
  fun x(time:Long)=((time-shift.startTime).toDouble()/duration).coerceIn(0.0,1.0).toFloat()*size.width
  val h=size.height/4f
  val colors=listOf(androidx.compose.ui.graphics.Color(0xFF69D6A0),androidx.compose.ui.graphics.Color(0xFFE6B65C),androidx.compose.ui.graphics.Color(0xFF559DE5))
  stats.intervals.forEach{v->drawRect(colors[when(v.type){ActivityType.LOADING->0;ActivityType.WAITING->1;else->2}],androidx.compose.ui.geometry.Offset(x(v.start),0f),androidx.compose.ui.geometry.Size((x(v.end)-x(v.start)).coerceAtLeast(0f),h*.8f))}
  motion.filter{it.rms?.isFinite()==true}.forEach{v->drawRect(colors[0].copy(alpha=((v.rms?:0.0)/2).coerceIn(.1,1.0).toFloat()),androidx.compose.ui.geometry.Offset(x(v.start),h),androidx.compose.ui.geometry.Size((x(v.end)-x(v.start)).coerceAtLeast(0f),h*.8f))}
  production.forEach{v->drawCircle(colors[2],3f,androidx.compose.ui.geometry.Offset(x(v.timestamp),h*2.4f))}
  battery.zipWithNext().filter{(a,b)->b.time-a.time in 1..120000L}.forEach{(a,b)->drawLine(colors[1],androidx.compose.ui.geometry.Offset(x(a.time),h*3+h*(100-a.level)/100),androidx.compose.ui.geometry.Offset(x(b.time),h*3+h*(100-b.level)/100),2f)}
  drawLine(androidx.compose.ui.graphics.Color.White,androidx.compose.ui.geometry.Offset(x(t),0f),androidx.compose.ui.geometry.Offset(x(t),size.height),2f)
 }
 Text("Activity · Motion · Production entries · Battery",style=MaterialTheme.typography.bodySmall)
 Text(clock(t),style=MaterialTheme.typography.titleMedium);Slider(fraction,{fraction=it})
 val activity=stats.intervals.firstOrNull{t>=it.start && t<it.end}
 val m=motion.firstOrNull{t>=it.start && t<it.end}
 val b=battery.lastOrNull{it.time<=t && t-it.time<=120000}
 MetricPair("Activity",activity?.type?.label ?: "Unknown","Motion RMS",m?.rms?.let{"%.2f m/s²".format(it)} ?: "No sample")
 val c=body.filter{it.timestamp<=t}.maxByOrNull{it.timestamp}
 MetricPair("Battery",b?.let{"${it.level}%"} ?: "No recent sample","Last fatigue",c?.let{"${it.fatigue}/10"} ?: "None")
 if(b!=null) Text("Battery sample: ${clock(b.time)}",style=MaterialTheme.typography.bodySmall)
 if(c!=null) Text("Body check-in: ${clock(c.timestamp)}",style=MaterialTheme.typography.bodySmall)
 val notes=effectiveEvents(events).filter{it.type=="NOTE" && kotlin.math.abs(it.timestamp-t)<=300000}
 if(notes.isNotEmpty()){Text("Nearby notes (±5 min)");notes.forEach{Text("${clock(it.timestamp)} · ${it.note}")}}
 Text("Production dots show entry times, not processing times.",style=MaterialTheme.typography.bodySmall)
 var details by remember(shift.id){mutableStateOf(false)}
 TextButton(onClick={details=!details}){Text(if(details) "Hide details" else "Data quality & methodology")}
 if(details){
 if(stats.physicalWork>0 && production.isNotEmpty())Text("Area per recorded physical work hour: %.1f m²/h".format(stats.productionArea*3600000/stats.physicalWork))
 Text("Motion windows: ${motion.size} · Battery samples: ${battery.size} · Body check-ins: ${body.size}")
 }
 if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
}
