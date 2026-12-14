package com.bullet.shifttrack

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.File
import java.time.Instant
import com.bullet.shifttrack.data.ShiftDatabase

object Diagnostics {
 private fun file(c: Context) = File(c.filesDir, "diagnostics.log")
 @Synchronized fun log(c: Context, category: String, message: String) {
  runCatching {
   val f = file(c)
   if (f.length() > 1024 * 1024) {
    val old = File(c.filesDir, "diagnostics.previous.log")
    old.delete(); f.renameTo(old)
   }
   f.appendText("${Instant.now()} [$category] ${message.replace('\n',' ').take(500)}\n")
  }
 }
 fun battery(c: Context): String {
  val b = c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
  val p = c.getSystemService(Context.POWER_SERVICE) as PowerManager
  return "battery=${b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}% powerSave=${p.isPowerSaveMode} screen=${p.isInteractive}"
 }
 @Synchronized fun read(c: Context): String = listOf(File(c.filesDir,"diagnostics.previous.log"),file(c)).filter { it.exists() }.joinToString("\n") { it.readText() }
}


private fun diagnosticSnapshot(c: Context, database: ShiftDatabase, full: Boolean): String = buildString {
 val mem = android.os.Debug.MemoryInfo(); android.os.Debug.getMemoryInfo(mem)
 appendLine("Process PSS: ${mem.totalPss} KiB; CPU since start: ${android.os.Process.getElapsedCpuTime()} ms")
 appendLine("Database files:")
 c.databaseList().sorted().forEach { name -> appendLine("$name: ${c.getDatabasePath(name).length()} bytes") }
 val sm = c.getSystemService(Context.SENSOR_SERVICE) as android.hardware.SensorManager
 for (type in listOf(android.hardware.Sensor.TYPE_ACCELEROMETER, android.hardware.Sensor.TYPE_GYROSCOPE, android.hardware.Sensor.TYPE_STEP_COUNTER)) {
  appendLine("Sensor $type: ${sm.getDefaultSensor(type)?.name ?: "Unavailable"}")
 }
 val db = database.openHelper.readableDatabase
 db.query("PRAGMA quick_check").use { q -> while(q.moveToNext()) appendLine("Room quick_check: ${q.getString(0)}") }
 db.query("PRAGMA foreign_key_check").use { q -> appendLine("Room foreign key violations: ${q.count}") }
 for ((name,table,columns) in listOf(Triple("motion.db","samples","shift,start,end,steps,rms,gyro"),Triple("battery.db","battery","shift,time,level,temp,charging,screen,saver,cpu,pss"))) {
  val f=c.getDatabasePath(name)
  if(!f.exists()) { appendLine("$name: no data"); continue }
  try {
   android.database.sqlite.SQLiteDatabase.openDatabase(f.path,null,android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use { local ->
    local.rawQuery("PRAGMA quick_check",null).use { q -> while(q.moveToNext()) appendLine("$name quick_check: ${q.getString(0)}") }
    local.rawQuery("SELECT shift,COUNT(*) FROM $table GROUP BY shift",null).use { q -> while(q.moveToNext()) appendLine("$name shift=${q.getLong(0)} samples=${q.getLong(1)}") }
    if(full) {
     appendLine("$name | $columns")
     local.rawQuery("SELECT $columns FROM $table ORDER BY shift,${if(table=="samples") "start" else "time"}",null).use { q -> while(q.moveToNext()) appendLine((0 until q.columnCount).joinToString(" | "){ if(q.isNull(it)) "null" else q.getString(it) }) }
    }
   }
  } catch(e: Exception) { appendLine("$name check failed: ${e.javaClass.simpleName}") }
 }
 appendLine("Recent service log (not a live service status):")
 appendLine(Diagnostics.read(c).lineSequence().filter { "[MOTION]" in it }.toList().takeLast(5).joinToString("\n"))
}

@Composable fun DiagnosticsPanel(database: ShiftDatabase) {
 val c = LocalContext.current
 val scope = rememberCoroutineScope()
 var status by remember { mutableStateOf("") }
 var busy by remember { mutableStateOf(false) }
 var snapshot by remember { mutableStateOf("") }
 val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
  if (uri != null) {
   busy = true
   scope.launch {
    try {
     withContext(Dispatchers.IO) {
      val report = buildString {
       appendLine("ShiftTrack diagnostics | ${Instant.now()} | ${Build.MODEL} | Android ${Build.VERSION.RELEASE}")
       appendLine(Diagnostics.battery(c))
       appendLine(diagnosticSnapshot(c,database,true))
       appendLine(Diagnostics.read(c))
       val db = database.openHelper.readableDatabase
       for (sql in listOf("SELECT id,startTime,endTime,isTest,deletedAt FROM shifts ORDER BY id DESC LIMIT 10", "SELECT shiftId,timestamp,type,source FROM events WHERE shiftId IN (SELECT id FROM shifts ORDER BY id DESC LIMIT 10) ORDER BY timestamp", "SELECT shiftId,COUNT(*) AS rows,SUM(quantity) AS sheets FROM production GROUP BY shiftId")) {
        appendLine(sql)
        db.query(sql).use { q -> while(q.moveToNext()) appendLine((0 until q.columnCount).joinToString(" | ") { if(q.isNull(it)) "null" else q.getString(it) }) }
       }
      }
      requireNotNull(c.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(report) }
     }
     status = "Diagnostic report saved"
    } catch(e: Exception) { status = "Export failed: ${e.javaClass.simpleName}" }
    finally { busy = false }
   }
  }
 }
 Card(Modifier.fillMaxWidth()) {
  Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
   Text("DIAGNOSTICS", style = MaterialTheme.typography.titleMedium)
   Text("Local rolling log. Includes event times and sensor summaries, not notes or photos.")
   OutlinedButton(enabled = !busy, onClick = { export.launch("ShiftTrack_Diagnostics_${System.currentTimeMillis()}.log") }) { Text("Export Diagnostic Report") }
   OutlinedButton(enabled = !busy, onClick = { busy=true; scope.launch { try { snapshot=withContext(Dispatchers.IO){ diagnosticSnapshot(c,database,false) } } catch(e:Exception){ status="Check failed: ${e.javaClass.simpleName}" } finally { busy=false } } }) { Text("Run Health Check") }
   if(snapshot.isNotBlank()) Text(snapshot, style=MaterialTheme.typography.bodySmall)
   if(status.isNotBlank()) Text(status)
  }
 }
}
