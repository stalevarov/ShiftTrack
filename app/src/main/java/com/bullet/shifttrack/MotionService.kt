package com.bullet.shifttrack

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.database.sqlite.*
import android.hardware.*
import android.os.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bullet.shifttrack.data.*
import com.bullet.shifttrack.domain.*
import kotlinx.coroutines.*
import kotlin.math.*

private fun prefs(c: Context) = c.getSharedPreferences("motion", Context.MODE_PRIVATE)
private fun allowed(c: Context) = Build.VERSION.SDK_INT < 29 || c.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
private fun launchMotion(c: Context) { if (allowed(c) && prefs(c).getBoolean("enabled",false)) runCatching { c.startForegroundService(Intent(c,MotionService::class.java)) } }
private data class Sample(val start:Long,val end:Long,val steps:Int?,val rms:Double?,val gyro:Double?)
private class MotionStore(c:Context):SQLiteOpenHelper(c,"motion.db",null,1) {
 override fun onCreate(db:SQLiteDatabase) { db.execSQL("CREATE TABLE samples (shift INTEGER NOT NULL, start INTEGER NOT NULL, end INTEGER NOT NULL, steps INTEGER, rms REAL, gyro REAL, PRIMARY KEY(shift,start))") }
 override fun onUpgrade(db:SQLiteDatabase,a:Int,b:Int) {}
 fun put(id:Long,s:Sample) { writableDatabase.execSQL("INSERT OR IGNORE INTO samples VALUES(?,?,?,?,?,?)",arrayOf<Any?>(id,s.start,s.end,s.steps,s.rms,s.gyro)) }
 fun read(id:Long):List<Sample> = readableDatabase.rawQuery("SELECT start,end,steps,rms,gyro FROM samples WHERE shift=? ORDER BY start",arrayOf(id.toString())).use { q -> buildList { while(q.moveToNext()) add(Sample(q.getLong(0),q.getLong(1),if(q.isNull(2)) null else q.getInt(2),if(q.isNull(3)) null else q.getDouble(3),if(q.isNull(4)) null else q.getDouble(4))) } }
}
class MotionService:Service(),SensorEventListener {
 private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
 private lateinit var sm:SensorManager
 private lateinit var store:MotionStore
 private var lock:PowerManager.WakeLock?=null
 private var job:Job?=null
 private var lastStep:Float?=null
 private var steps=0; private var stepSeen=false
 private var sum=0.0; private var n=0; private var gs=0.0; private var gn=0
 private var gravity:DoubleArray?=null
 private var lastAccel=0L; private var lastGyro=0L
 private var rawAccel=0; private var rawGyro=0
 private var windowStart=0L
 private var recordingId:Long?=null
 companion object { private var instance:MotionService?=null
  suspend fun flushBeforeEnd(id:Long) { withContext(Dispatchers.Main) { instance?.takeIf{it.recordingId==id}?.flushWindow(System.currentTimeMillis()) } }
 }
 private suspend fun flushWindow(end:Long) {
  val id=recordingId ?: return
  val duration=end-windowStart
  if(duration<=0)return
  val sample=Sample(windowStart,end,if(stepSeen)steps else null,if(n>=maxOf(1L,duration/200L))sqrt(sum/n) else null,if(gn>=maxOf(1L,duration/200L))sqrt(gs/gn) else null)
  steps=0;sum=0.0;n=0;gs=0.0;gn=0;rawAccel=0;rawGyro=0;windowStart=end
  if(duration<=20000 && (sample.rms!=null || sample.gyro!=null || sample.steps!=null)) withContext(Dispatchers.IO){store.put(id,sample)}
 }
 override fun onBind(i:Intent?) : IBinder?=null
 override fun onCreate() { super.onCreate(); instance=this; Diagnostics.log(this,"MOTION","Service created"); sm=getSystemService(SENSOR_SERVICE) as SensorManager; store=MotionStore(this) }
 override fun onStartCommand(i:Intent?,flags:Int,startId:Int):Int {
  if(!allowed(this)||!prefs(this).getBoolean("enabled",false)){stopSelf();return START_NOT_STICKY}
  val nm=getSystemService(NOTIFICATION_SERVICE) as NotificationManager
  nm.createNotificationChannel(NotificationChannel("motion","Shift motion",NotificationManager.IMPORTANCE_LOW))
  val pi=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
  startForeground(80,Notification.Builder(this,"motion").setSmallIcon(android.R.drawable.ic_menu_compass).setContentTitle("ShiftTrack motion recording").setContentText("Motion sensors active during shift").setContentIntent(pi).setOngoing(true).build())
  if(job!=null)return START_STICKY
  job=scope.launch {
   val dao=ShiftDatabase.get(this@MotionService).dao()
   val id=dao.getActiveShift()?.id ?: run {stopSelf();return@launch}
   lock=(getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"ShiftTrack:Motion").apply { acquire(12*60*60*1000L) }
   listOf(Sensor.TYPE_ACCELEROMETER,Sensor.TYPE_GYROSCOPE,Sensor.TYPE_STEP_COUNTER).forEach { type -> sm.getDefaultSensor(type)?.let { sm.registerListener(this@MotionService,it,100000) } }
   recordingId=id; windowStart=System.currentTimeMillis()
   var lastLog=0L
   while(isActive){
    delay(10000)
    val end=System.currentTimeMillis(); val active=dao.getActiveShift()
    val finished = active?.id != id
    if(finished){stopSelf();break}
    if(end-lastLog >= 60000L) {
     Diagnostics.log(this@MotionService,"MOTION","shift=$id windowMs=${end-windowStart} accel=$n gyro=$gn rawAccel=$rawAccel rawGyro=$rawGyro steps=$steps ${Diagnostics.battery(this@MotionService)}")
     lastLog=end
     withContext(Dispatchers.IO){BatteryRecorder.record(this@MotionService,id)}
    }
    flushWindow(System.currentTimeMillis())
    if(finished || !prefs(this@MotionService).getBoolean("enabled",false)){stopSelf();break}
   }
  }
  return START_STICKY
 }
 override fun onSensorChanged(e:SensorEvent){
  when(e.sensor.type){
   Sensor.TYPE_STEP_COUNTER -> { val v=e.values[0];lastStep?.let { if(v>=it)steps+=(v-it).toInt() };lastStep=v;stepSeen=true }
   Sensor.TYPE_ACCELEROMETER -> { rawAccel++; if(lastAccel!=0L && e.timestamp-lastAccel<90_000_000L)return; lastAccel=e.timestamp; val g=gravity ?: DoubleArray(3){e.values[it].toDouble()}.also{gravity=it};var a=0.0;for(j in 0..2){g[j]=0.9*g[j]+0.1*e.values[j];a+=(e.values[j]-g[j]).pow(2)};sum+=a;n++ }
   Sensor.TYPE_GYROSCOPE -> {rawGyro++; if(lastGyro!=0L && e.timestamp-lastGyro<90_000_000L)return; lastGyro=e.timestamp; for(j in 0..2)gs+=e.values[j].toDouble().pow(2);gn++}
  }
 }
 override fun onAccuracyChanged(s:Sensor?,a:Int){}
 override fun onDestroy(){if(instance===this)instance=null;Diagnostics.log(this,"MOTION","Service stopped");scope.cancel();sm.unregisterListener(this);lock?.let{if(it.isHeld)it.release()};super.onDestroy()}
}
@Composable fun MotionController(id:Long?){val c=LocalContext.current;LaunchedEffect(id){if(id!=null)launchMotion(c)}}
@Composable fun MotionSettings(){
 val c=LocalContext.current;val p=remember{prefs(c)};var enabled by remember{mutableStateOf(p.getBoolean("enabled",false))};var stride by remember{mutableStateOf(p.getFloat("stride",0.75f).toString())};val scope=rememberCoroutineScope()
 val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){if(allowed(c)&&enabled)scope.launch{if(ShiftDatabase.get(c).dao().getActiveShift()!=null)launchMotion(c)}}
 Text("Motion tracking",style=MaterialTheme.typography.titleLarge)
 Row { Text("Record during shifts",Modifier.weight(1f));Switch(enabled,{v->enabled=v;p.edit().putBoolean("enabled",v).apply();if(v){val permissions=mutableListOf<String>();if(Build.VERSION.SDK_INT>=29)permissions.add(Manifest.permission.ACTIVITY_RECOGNITION);if(Build.VERSION.SDK_INT>=33)permissions.add(Manifest.permission.POST_NOTIFICATIONS);if(permissions.isNotEmpty())request.launch(permissions.toTypedArray()) else scope.launch{if(ShiftDatabase.get(c).dao().getActiveShift()!=null)launchMotion(c)}}else c.stopService(Intent(c,MotionService::class.java))}) }
 OutlinedTextField(stride,{stride=it;it.toFloatOrNull()?.takeIf{v->v in 0.2f..2f}?.let{v->p.edit().putFloat("stride",v).apply()}},label={Text("Step length (metres)")})
 val sm=c.getSystemService(Context.SENSOR_SERVICE) as SensorManager
 listOf(Sensor.TYPE_ACCELEROMETER,Sensor.TYPE_GYROSCOPE,Sensor.TYPE_STEP_COUNTER).forEach{Text(sm.getDefaultSensor(it)?.name ?: "Sensor unavailable")}
 Text(if(allowed(c))"Activity permission granted" else "Activity permission required. Enable tracking to request it.")
 Text("Keep the phone in the same pocket. Recording gaps are not rest. A persistent notification indicates recording.")
}
@Composable fun MotionPanel(shift:ShiftEntity,stats:ShiftStatistics){
 val c=LocalContext.current;var samples by remember(shift.id){mutableStateOf(emptyList<Sample>())}
 LaunchedEffect(shift.id,shift.endTime){val store=MotionStore(c);try{while(true){samples=withContext(Dispatchers.IO){store.read(shift.id)};if(shift.endTime != null) break; delay(10000)}}finally{store.close()}}
 val bounded=samples.filter{it.start>=shift.startTime && it.end<=shift.startTime+stats.elapsed && it.end>it.start}.sortedBy{it.start};var lastEnd=shift.startTime;val clean=bounded.filter{if(it.start<lastEnd)false else {lastEnd=it.end;true}};val valid=clean.filter{it.rms?.isFinite()==true && it.rms>=0};val coverage=valid.sumOf{it.end-it.start};val moving=valid.filter{it.rms!!>=0.35}.sumOf{it.end-it.start};val steps=clean.mapNotNull{it.steps?.takeIf{v->v>=0}};val count=steps.sum();val stride=prefs(c).getFloat("stride",0.75f)
 Text("Motion & Activity",style=MaterialTheme.typography.titleLarge)
 if(samples.isEmpty())Text("No motion data recorded for this shift.")
 MetricPair("Steps",if(steps.isEmpty()) "Unavailable" else count.toString(),"Estimated distance",if(steps.isEmpty()) "Unavailable" else "%.2f km".format(count*stride/1000))
 val missing=(stats.elapsed-coverage).coerceAtLeast(0L)
 MetricPair("Moving time","${moving/60000} min","Coverage","${coverage/60000} / ${stats.elapsed/60000} min")
 if(missing>0) Text("Unmeasured: ${missing/60000} min",color=MaterialTheme.colorScheme.secondary)
 var technical by remember(shift.id){mutableStateOf(false)}
 val peaks=remember(valid){listOf(5,15,30).map { minutes ->
  val duration=minutes*60000L
  val peak=valid.maxOfOrNull { last ->
   val a=last.end-duration
   val first=valid.binarySearchBy(a){it.end}.let{if(it<0) -it-1 else it}; val rows=valid.subList(first,valid.size).takeWhile{it.start<last.end}
   val measured=rows.sumOf{(minOf(it.end,last.end)-maxOf(it.start,a)).coerceAtLeast(0L)}
   if(measured<duration*0.9) -1.0 else sqrt(rows.sumOf{it.rms!!.pow(2)*(minOf(it.end,last.end)-maxOf(it.start,a)).coerceAtLeast(0L)}/measured)
  }
  minutes to peak
 }}
 TextButton(onClick={technical=!technical}){Text(if(technical) "Hide technical details" else "Technical details")}
 if(technical){
 peaks.forEach{(m,v)->Text("Peak ${m} min RMS: ${if(v==null || v<0) "Unavailable" else "%.2f m/s²".format(v)}")}
 Text("Peaks require at least 90% measured coverage.")
 Text("Movement detected: ${moving/60000} min; low movement: ${(coverage-moving)/60000} min")
 }
 MotionCharts(shift,stats,clean,stride)
 Text("Hourly movement (experimental threshold)")
 clean.groupBy{(it.start-shift.startTime).coerceAtLeast(0)/3600000}.toSortedMap().forEach{(h,rows)->val v=rows.mapNotNull{it.rms};val r=if(v.isEmpty())null else (v.count{it>=0.35}.toFloat()/v.size);val st=rows.mapNotNull{it.steps};Text("${clock(shift.startTime+h*3600000,"HH:mm")} | ${if(st.isEmpty()) "Steps unavailable" else "${st.sum()} steps"}");if(r!=null)LinearProgressIndicator(progress={r},modifier=Modifier.fillMaxWidth()) else Text("Motion unavailable")}
 Text("Movement by recorded activity")
 ActivityType.entries.forEach{type->val duration=valid.filter{it.rms!!>=0.35}.sumOf{s->stats.intervals.filter{it.type==type}.sumOf{i->(minOf(i.end,s.end)-maxOf(i.start,s.start)).coerceAtLeast(0)}};Text("${type.label}: ${duration/60000} min moving")}
 Text("Phone movement is not a measurement of lifting load. Low movement does not mean rest.")
}

private data class MotionBin(val start:Long,val end:Long,val steps:Double?,val rms:Double?,val gyro:Double?)
@Composable private fun MotionCharts(shift:ShiftEntity,stats:ShiftStatistics,samples:List<Sample>,stride:Float){
 var minutes by remember(shift.id){mutableStateOf(15)}
 val end=shift.startTime+stats.elapsed
 val bins=remember(samples,minutes,end){
  val step=minutes*60000L
  generateSequence(shift.startTime){it+step}.takeWhile{it<end}.take(2000).map{a->
   val b=minOf(a+step,end)
   val rows=samples.mapNotNull{s->val overlap=(minOf(b,s.end)-maxOf(a,s.start)).coerceAtLeast(0);if(overlap>0) s to overlap else null}
   fun mean(f:(Sample)->Double?):Double? {val v=rows.mapNotNull{(s,t)->f(s)?.let{it to t}};return if(v.isEmpty())null else v.sumOf{it.first*it.second}/v.sumOf{it.second}}
   val counts=rows.mapNotNull{(s,t)->s.steps?.let{it.toDouble()*t/(s.end-s.start).coerceAtLeast(1)}}
   MotionBin(a,b,if(counts.isEmpty())null else counts.sum(),mean{it.rms},mean{it.gyro})
  }.toList()
 }
 Text("Motion charts",style=MaterialTheme.typography.titleLarge)
 Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){listOf(5,15,30,60).forEach{m->FilterChip(selected=minutes==m,onClick={minutes=m},label={Text("${m}m")})}}
 if(samples.isEmpty()){Text("Charts will appear after recording sensor data.");return}
 MotionPlot("Movement RMS (m/s²)",bins,bins.map{it.rms},false)
 MotionPlot("Steps per interval (estimated allocation)",bins,bins.map{it.steps},true)
 var total=0.0
 MotionPlot("Cumulative recorded steps",bins,bins.map{b->b.steps?.let{total+=it;total}},false)
 total=0.0
 MotionPlot("Cumulative estimated distance (km)",bins,bins.map{b->b.steps?.let{total+=it*stride/1000;total}},false)
 MotionPlot("Rotation RMS (rad/s)",bins,bins.map{it.gyro},false)
 Text("Movement and recorded activity",style=MaterialTheme.typography.titleMedium)
 val colors=mapOf(ActivityType.LOADING to Color(0xFF69D6A0),ActivityType.WAITING to Color(0xFFE6B65C),ActivityType.AUXILIARY to Color(0xFF559DE5),ActivityType.BREAK to Color(0xFFB39DDB))
 Canvas(Modifier.fillMaxWidth().height(28.dp)){
  val span=stats.elapsed.coerceAtLeast(1).toFloat()
  stats.intervals.forEach{i->val x=((i.start-shift.startTime)/span).coerceIn(0f,1f)*size.width;val r=((i.end-shift.startTime)/span).coerceIn(0f,1f)*size.width;drawRect(colors[i.type]?:Color.Gray,Offset(x,0f),Size((r-x).coerceAtLeast(0f),size.height))}
 }
 Text("Green Loading · Amber Waiting · Blue Auxiliary · Purple Break · Grey Other")
 MotionPlot("Movement on same shift timeline",bins,bins.map{it.rms},true)
 Text("Movement heatmap",style=MaterialTheme.typography.titleMedium)
 val peak=bins.mapNotNull{it.rms}.maxOrNull()?.coerceAtLeast(0.01)?:1.0
 Canvas(Modifier.fillMaxWidth().height(42.dp)){val w=size.width/bins.size.coerceAtLeast(1);bins.forEachIndexed{i,b->drawRect(b.rms?.let{Color(0xFF69D6A0).copy(alpha=(0.12+0.88*it/peak).toFloat().coerceIn(0f,1f))}?:Color.DarkGray,Offset(i*w,0f),Size((w-1).coerceAtLeast(0.5f),size.height))}}
 Text("Grey = missing data. Colour intensity is relative to this shift.")
}
@Composable private fun MotionPlot(label:String,bins:List<MotionBin>,values:List<Double?>,bars:Boolean){
 var selected by remember(bins){mutableStateOf(-1)}
 val max=values.filterNotNull().maxOrNull()?.coerceAtLeast(0.001)?:1.0
 val color=MaterialTheme.colorScheme.primary
 val grid=MaterialTheme.colorScheme.onSurface.copy(alpha=0.15f)
 Text(label,style=MaterialTheme.typography.titleMedium)
 Text("Max: ${"%.2f".format(max)}")
 Canvas(Modifier.fillMaxWidth().height(150.dp).pointerInput(bins){detectTapGestures{p->selected=(p.x/size.width*bins.size).toInt().coerceIn(0,(bins.size-1).coerceAtLeast(0))}}){
  val w=size.width/bins.size.coerceAtLeast(1);val h=size.height
  for(j in 0..4){val y=h*j/4;drawLine(grid,Offset(0f,y),Offset(size.width,y))}
  var prev:Offset?=null
  values.forEachIndexed{i,v->if(v==null){prev=null;drawRect(grid,Offset(i*w,0f),Size(w,h))}else{val y=h-(v/max).toFloat()*h;val p=Offset((i+0.5f)*w,y);if(bars)drawRect(color,Offset(i*w,y),Size((w-1).coerceAtLeast(0.5f),h-y))else{prev?.let{drawLine(color,it,p,2.dp.toPx())};drawCircle(color,2.dp.toPx(),p);prev=p}}}
  if(selected in bins.indices){val x=(selected+0.5f)*w;drawLine(Color.Gray,Offset(x,0f),Offset(x,h),2.dp.toPx())}
 }
 Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(bins.firstOrNull()?.let{clock(it.start,"HH:mm") }?: "");Text(bins.lastOrNull()?.let{clock(it.end,"HH:mm")}?: "")}
 if(selected in bins.indices)Text("${clock(bins[selected].start,"HH:mm")} to ${clock(bins[selected].end,"HH:mm")}: ${values[selected]?.let{"%.2f".format(it)}?:"No data"}")
}
