package com.bullet.shifttrack
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalContext
import com.bullet.shifttrack.data.ShiftDatabase
import kotlinx.coroutines.*
import org.json.*
import java.util.zip.*

@Composable fun DataManagementPanel(db:ShiftDatabase, includeBackup:Boolean = true){
 val c=LocalContext.current;val scope=rememberCoroutineScope();var mode by remember{mutableStateOf("JSON")};var busy by remember{mutableStateOf(false)};var message by remember{mutableStateOf("")};var section by remember{mutableStateOf("Export")}
 val launcher=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
 if(uri==null){busy=false}else scope.launch{try{withContext(Dispatchers.IO){
 require(db.dao().getActiveShift()==null){"End shift before exporting"}
 val root=snapshot(db);val checks=JSONArray()
 for((file,table) in listOf("motion.db" to "samples","battery.db" to "battery")){
 val rows=JSONArray();val path=c.getDatabasePath(file)
 if(path.exists())SQLiteDatabase.openDatabase(path.path,null,SQLiteDatabase.OPEN_READONLY).use{sql->sql.rawQuery("PRAGMA integrity_check",null).use{q->while(q.moveToNext())checks.put("$file: ${q.getString(0)}")};sql.rawQuery("SELECT * FROM $table",null).use{q->while(q.moveToNext()){val row=JSONObject();for(i in 0 until q.columnCount)row.put(q.getColumnName(i),when(q.getType(i)){Cursor.FIELD_TYPE_NULL->JSONObject.NULL;Cursor.FIELD_TYPE_INTEGER->q.getLong(i);Cursor.FIELD_TYPE_FLOAT->q.getDouble(i);else->q.getString(i)});rows.put(row)}}};root.put(table,rows)
 }
 val ratings=JSONObject();c.getSharedPreferences("shift_ratings",0).all.forEach{(k,v)->ratings.put(k,runCatching{JSONObject(v.toString())}.getOrElse{JSONObject().put("raw",v.toString())})};root.put("shift_ratings",ratings);root.put("integrity",checks);root.put("exportFormat","ShiftTrack raw data v1")
 val ids=root.getJSONArray("shifts");val valid=(0 until ids.length()).map{ids.getJSONObject(it).getLong("id")}.toSet();for(t in listOf("events","production","physical_condition","ai_analysis","production_reports","samples","battery")){val a=root.optJSONArray(t)?:continue;var missing=0;for(i in 0 until a.length()){val r=a.getJSONObject(i);if(r.optLong(if(t=="samples"||t=="battery")"shift" else "shiftId",-1) !in valid)missing++};checks.put("$t orphan rows: $missing")}
 requireNotNull(c.contentResolver.openOutputStream(uri,"w")).use{out->if(mode=="JSON")out.write(root.toString(2).toByteArray())else ZipOutputStream(out).use{zip->fun entry(n:String,s:String){zip.putNextEntry(ZipEntry(n));zip.write(s.toByteArray());zip.closeEntry()};entry("all_data.json",root.toString(2));fun field(v:Any?):String{var s=if(v==null||v==JSONObject.NULL)"" else v.toString();if(s.firstOrNull() in listOf('=','+','-','@','\t','\r'))s="'"+s;return "\""+s.replace("\"","\"\"")+"\""};for(k in root.keys()){val a=root.optJSONArray(k)?:continue;if(a.length()==0||a.optJSONObject(0)==null)continue;val cols=a.getJSONObject(0).keys().asSequence().toList();entry("$k.csv",buildString{appendLine(cols.joinToString(","){field(it)});for(i in 0 until a.length()){val r=a.getJSONObject(i);appendLine(cols.joinToString(","){field(r.opt(it))})}})}}}
 };message="Export saved"}catch(e:Exception){message="Export failed: ${e.message}"}finally{busy=false}}}
 Text("DATA MANAGEMENT",style=MaterialTheme.typography.titleLarge)
 Row{(if(includeBackup) listOf("Export","PDF","Backup") else listOf("Export","PDF")).forEach{n->TextButton(onClick={section=n}){Text(n)}}}
 when(section){"PDF"->ReportExportPanel(db);"Backup"->BackupPanel(db);else->{Text("Raw exports include private notes and health ratings. Photos are not embedded. End shift first.");Button(enabled=!busy,onClick={mode="JSON";busy=true;launcher.launch("ShiftTrack_raw.json")}){Text("Export raw JSON")};Button(enabled=!busy,onClick={mode="ZIP";busy=true;launcher.launch("ShiftTrack_tables.zip")}){Text("Export CSV + JSON ZIP")};Text(message)}}
}
