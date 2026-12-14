package com.bullet.shifttrack

import android.content.*
import android.os.*
import android.database.sqlite.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bullet.shifttrack.data.ShiftEntity
import kotlinx.coroutines.*

internal data class BatterySample(val time:Long,val level:Int,val temp:Int,val charging:Boolean,val screen:Boolean,val saver:Boolean,val cpu:Long,val pss:Int)
internal class BatteryStore(c:Context):SQLiteOpenHelper(c,"battery.db",null,1){
 override fun onCreate(db:SQLiteDatabase){db.execSQL("CREATE TABLE battery (shift INTEGER, time INTEGER, level INTEGER, temp INTEGER, charging INTEGER, screen INTEGER, saver INTEGER, cpu INTEGER, pss INTEGER, PRIMARY KEY(shift,time))")}
 override fun onUpgrade(db:SQLiteDatabase,a:Int,b:Int){}
 fun read(id:Long):List<BatterySample> = readableDatabase.rawQuery("SELECT time,level,temp,charging,screen,saver,cpu,pss FROM battery WHERE shift=? ORDER BY time",arrayOf(id.toString())).use{q->buildList{while(q.moveToNext())add(BatterySample(q.getLong(0),q.getInt(1),q.getInt(2),q.getInt(3)!=0,q.getInt(4)!=0,q.getInt(5)!=0,q.getLong(6),q.getInt(7)))}}
}
internal object BatteryRecorder {
 @Synchronized fun record(c:Context,id:Long){runCatching{
  val b=c.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
  val level=b.getIntExtra(BatteryManager.EXTRA_LEVEL,-1); val scale=b.getIntExtra(BatteryManager.EXTRA_SCALE,100)
  if(level<0 || scale<=0)return
  val p=c.getSystemService(Context.POWER_SERVICE) as PowerManager
  val now=System.currentTimeMillis(); val mem=Debug.MemoryInfo(); Debug.getMemoryInfo(mem)
  BatteryStore(c).use{store->
   val db=store.writableDatabase
   val recent=db.rawQuery("SELECT MAX(time) FROM battery WHERE shift=?",arrayOf(id.toString())).use{q->if(q.moveToFirst()&&!q.isNull(0))q.getLong(0) else 0L}
   if(now-recent<55000L && now>=recent)return
   db.execSQL("INSERT OR IGNORE INTO battery VALUES(?,?,?,?,?,?,?,?,?)",arrayOf<Any>(id,now,level*100/scale,b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,-999),if(b.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0)1 else 0,if(p.isInteractive)1 else 0,if(p.isPowerSaveMode)1 else 0,android.os.Process.getElapsedCpuTime(),mem.totalPss))}
 }.onFailure{Diagnostics.log(c,"BATTERY","Sample failed: ${it.javaClass.simpleName}")}}
}
@Composable fun BatteryController(id:Long?){val c=LocalContext.current.applicationContext;LaunchedEffect(id){if(id!=null)while(true){withContext(Dispatchers.IO){BatteryRecorder.record(c,id)};delay(60000)}}}
@Composable fun BatteryPanel(shift:ShiftEntity){
 val c=LocalContext.current;var samples by remember(shift.id){mutableStateOf(emptyList<BatterySample>())}
 LaunchedEffect(shift.id,shift.endTime){while(true){samples=withContext(Dispatchers.IO){BatteryStore(c).use{it.read(shift.id)}};if(shift.endTime!=null)break;delay(15000)}}
 Text("Battery analytics",style=MaterialTheme.typography.titleLarge)
 if(samples.isEmpty()){Text("No battery samples for this shift.");return}
 val first=samples.first();val last=samples.last();val pairs=samples.zipWithNext().filter{(a,b)->b.time-a.time in 1..120000L};val observed=pairs.sumOf{(a,b)->b.time-a.time};val discharge=pairs.filter{(a,b)->!a.charging&&!b.charging};val drain=discharge.sumOf{(a,b)->(a.level-b.level).coerceAtLeast(0)};val hours=discharge.sumOf{(a,b)->b.time-a.time}/3600000.0
 MetricPair("First recorded","${first.level}%","Latest","${last.level}%")
 MetricPair("Observed discharge","$drain pp","Average discharge",if(hours>0) "%.2f pp/h".format(drain/hours) else "Unavailable")
 Text("Whole-device discharge",style=MaterialTheme.typography.bodySmall)
 Canvas(Modifier.fillMaxWidth().height(150.dp)){
  val span=(last.time-first.time).coerceAtLeast(1L).toFloat()
  for(v in 0..4){val y=size.height*v/4;drawLine(Color.Gray.copy(alpha=.3f),Offset(0f,y),Offset(size.width,y))}
  pairs.forEach{(a,b)->drawLine(Color(0xFF69D6A0),Offset((a.time-first.time)/span*size.width,size.height*(100-a.level)/100),Offset((b.time-first.time)/span*size.width,size.height*(100-b.level)/100),3f)}
 }
 MetricPair("Observed coverage","${observed/60000} min","Temperature",if(last.temp == -999) "Unavailable" else "${last.temp/10.0} °C")
 var details by remember(shift.id){mutableStateOf(false)}
 TextButton(onClick={details=!details}){Text(if(details) "Hide details" else "Screen, charging & diagnostics")}
 if(details){
 Text("Observed coverage: ${observed/60000} min")
 Text("Screen on (sampled): ${pairs.filter{it.first.screen}.sumOf{it.second.time-it.first.time}/60000} min")
 Text("Screen off (sampled): ${pairs.filter{!it.first.screen}.sumOf{it.second.time-it.first.time}/60000} min")
 Text("Charging (sampled): ${pairs.filter{it.first.charging}.sumOf{it.second.time-it.first.time}/60000} min")
 Text("Power saving (sampled): ${pairs.filter{it.first.saver}.sumOf{it.second.time-it.first.time}/60000} min")
 Text("Battery temperature: ${if(last.temp == -999) "Unavailable" else "${last.temp/10.0} °C"}")
 Text("ShiftTrack memory: ${last.pss/1024} MiB PSS")
 Text("Process CPU time at last sample: ${last.cpu/1000} s (since process start)")
 Text("Whole-device discharge, not app-specific energy. Screen and charging durations are estimates from minute samples. Background coverage requires Motion service.")
 }
}
