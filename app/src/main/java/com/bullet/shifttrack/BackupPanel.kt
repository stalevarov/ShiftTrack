package com.bullet.shifttrack

import android.database.Cursor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.bullet.shifttrack.data.ShiftDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray

private val tables = listOf("shifts", "events", "production", "physical_condition", "ai_analysis", "settings", "production_reports")

internal suspend fun snapshot(db: ShiftDatabase): JSONObject = db.withTransaction {
    val result = JSONObject().put("format", "ShiftTrack").put("schema", 4)
    val sql = db.openHelper.writableDatabase
    tables.forEach { table ->
        val rows = JSONArray()
        sql.query("SELECT * FROM $table ORDER BY id").use { c ->
            while (c.moveToNext()) {
                val row = JSONObject()
                for (i in 0 until c.columnCount) {
                    val value: Any = when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                        else -> c.getString(i)
                    }
                    row.put(c.getColumnName(i), value)
                }
                rows.put(row)
            }
        }
        result.put(table, rows)
    }
    result
}

private suspend fun restoreEmpty(db: ShiftDatabase, root: JSONObject) = db.withTransaction {
    require(root.getString("format") == "ShiftTrack" && root.getInt("schema") in 2..4) { "Unsupported backup" }
    val sql = db.openHelper.writableDatabase
    tables.filter { it != "settings" }.forEach { table ->
        sql.query("SELECT COUNT(*) FROM $table").use { c -> c.moveToFirst(); require(c.getLong(0) == 0L) { "Restore requires an empty history. Existing records were not changed." } }
    }
    tables.forEach { table ->
        val columns = mutableListOf<String>()
        sql.query("PRAGMA table_info($table)").use { c -> while (c.moveToNext()) columns.add(c.getString(1)) }
        val rows = root.optJSONArray(table) ?: JSONArray()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            if (root.getInt("schema") < 4 && table == "shifts") row.put("deletedAt", JSONObject.NULL)
            if (root.getInt("schema") == 2 && table == "production") { row.put("reportId", JSONObject.NULL); row.put("areaOverride", JSONObject.NULL) }; require(row.keys().asSequence().toSet() == columns.toSet()) { "Invalid columns in $table" }
            val args = columns.map { name -> row.get(name).let { if (it == JSONObject.NULL) null else it } }.toTypedArray()
            val verb = if (table == "settings") "INSERT OR REPLACE" else "INSERT"
            sql.execSQL("$verb INTO $table (${columns.joinToString(",")}) VALUES (${columns.joinToString(",") { "?" }})", args)
        }
    }
    sql.query("PRAGMA foreign_key_check").use { require(!it.moveToFirst()) { "Invalid foreign keys" } }
    sql.query("SELECT COUNT(*) FROM shifts WHERE endTime IS NULL").use { it.moveToFirst(); require(it.getLong(0) <= 1) { "Multiple active shifts" } }
    Unit
}

private fun csv(root: JSONObject): String = buildString {
    fun field(v: Any?): String {
        var text = if (v == null || v == JSONObject.NULL) "" else v.toString()
        if (text.firstOrNull() in listOf('=', '+', '-', '@', '\t', '\r')) text = "'" + text
        return "\"" + text.replace("\"", "\"\"") + "\""
    }
    appendLine("table,id,shiftId,timestamp,type,note,source,replacesEventId,record_json")
    tables.forEach { table ->
        val rows = root.getJSONArray(table)
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            appendLine((listOf(table) + listOf("id","shiftId","timestamp","type","note","source","replacesEventId").map { r.opt(it) } + r.toString()).joinToString(",") { field(it) })
        }
    }
}

internal suspend fun fullSnapshot(db: ShiftDatabase, context: android.content.Context): JSONObject {
    require(db.dao().getActiveShift() == null) { "End the active shift before backup" }
    val root = snapshot(db)
    return withContext(Dispatchers.IO) {
        val photos = JSONObject()
        val reports = root.getJSONArray("production_reports")
        for (i in 0 until reports.length()) {
            val uri = reports.getJSONObject(i).getString("photo")
            if (uri.isNotBlank() && !photos.has(uri)) {
                val bytes = requireNotNull(context.contentResolver.openInputStream(android.net.Uri.parse(uri))).use { it.readBytes() }
                photos.put(uri, android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
            }
        }
        val motion = JSONArray()
        val path = context.getDatabasePath("motion.db")
        if (path.exists()) android.database.sqlite.SQLiteDatabase.openDatabase(path.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use { sql ->
            sql.rawQuery("SELECT shift,start,end,steps,rms,gyro FROM samples", null).use { c ->
                while (c.moveToNext()) {
                    val row = JSONArray()
                    for (i in 0..5) row.put(if (c.isNull(i)) JSONObject.NULL else if (i < 4) c.getLong(i) else c.getDouble(i))
                    motion.put(row)
                }
            }
        }
        val battery = JSONArray()
        val batteryPath = context.getDatabasePath("battery.db")
        if (batteryPath.exists()) android.database.sqlite.SQLiteDatabase.openDatabase(batteryPath.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use { sql ->
            sql.rawQuery("SELECT shift,time,level,temp,charging,screen,saver,cpu,pss FROM battery", null).use { c ->
                while(c.moveToNext()) { val row = JSONArray(); for(i in 0..8) row.put(if(c.isNull(i)) JSONObject.NULL else c.getLong(i)); battery.put(row) }
            }
        }
        val ratings = JSONObject()
        context.getSharedPreferences("shift_ratings",0).all.forEach { (k,v) -> ratings.put(k, v as String) }
        root.put("battery",battery).put("ratings",ratings).put("backupRevision",2)
        root.put("photos", photos).put("motion", motion).put("fullBackup", true)
        val prefs = context.getSharedPreferences("motion", 0)
        root.put("motionStride", prefs.getFloat("stride", 0.75f).toDouble()).put("motionEnabled", prefs.getBoolean("enabled", false))
        root
    }
}

private suspend fun restoreFull(db: ShiftDatabase, context: android.content.Context, root: JSONObject) {
    if (!root.optBoolean("fullBackup")) { restoreEmpty(db, root); return }
    require(db.dao().getActiveShift() == null) { "End the active shift first" }
    val created = mutableListOf<android.net.Uri>()
    val motionPath = context.getDatabasePath("motion.db")
    var motionWritten = false
    var batteryWritten = false
    val ratingPrefs = context.getSharedPreferences("shift_ratings",0)
    val batteryPath = context.getDatabasePath("battery.db")
    require(ratingPrefs.all.isEmpty()) { "Rating history must be empty" }
    val ids = root.getJSONArray("shifts").let { a -> (0 until a.length()).map { a.getJSONObject(it).getLong("id") }.toSet() }
    val ratings = root.optJSONObject("ratings") ?: JSONObject()
    for(k in ratings.keys()) { require(k.toLongOrNull() in ids); JSONObject(ratings.getString(k)) }
    val battery = root.optJSONArray("battery") ?: JSONArray()
    for(i in 0 until battery.length()) { val r = battery.getJSONArray(i); require(r.length()==9 && r.getLong(0) in ids); for(j in 1..8) if(!r.isNull(j)) r.getLong(j) }
    db.withTransaction { tables.filter { it != "settings" }.forEach { t -> db.openHelper.writableDatabase.query("SELECT COUNT(*) FROM $t").use { it.moveToFirst(); require(it.getLong(0)==0L) { "Restore requires empty history" } } } }
    try {
        withContext(Dispatchers.IO) {
            val photos = root.getJSONObject("photos")
            val reports = root.getJSONArray("production_reports")
            val mapping = mutableMapOf<String, String>()
            for (i in 0 until reports.length()) {
                val report = reports.getJSONObject(i)
                val old = report.getString("photo")
                if (old.isBlank()) continue
                val replacement = mapping[old] ?: run {
                    val bytes = android.util.Base64.decode(photos.getString(old), android.util.Base64.DEFAULT)
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "Restored_${java.util.UUID.randomUUID()}.jpg")
                        put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        if (android.os.Build.VERSION.SDK_INT >= 29) put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/ShiftTrack/Production/Restored")
                    }
                    val uri = requireNotNull(context.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
                    created.add(uri)
                    requireNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(bytes) }
                    uri.toString().also { mapping[old] = it }
                }
                report.put("photo", replacement)
            }
            motionPath.parentFile?.mkdirs()
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(motionPath, null).use { sql ->
                sql.execSQL("CREATE TABLE IF NOT EXISTS samples (shift INTEGER NOT NULL, start INTEGER NOT NULL, end INTEGER NOT NULL, steps INTEGER, rms REAL, gyro REAL, PRIMARY KEY(shift,start))")
                sql.rawQuery("SELECT COUNT(*) FROM samples", null).use { it.moveToFirst(); require(it.getLong(0) == 0L) { "Motion history must be empty" } }
                sql.beginTransaction()
                try {
                    val rows = root.getJSONArray("motion")
                    val shifts = root.getJSONArray("shifts")
                    val ids = (0 until shifts.length()).map { shifts.getJSONObject(it).getLong("id") }.toSet()
                    for (i in 0 until rows.length()) {
                        val r = rows.getJSONArray(i)
                        require(r.length() == 6 && r.getLong(0) in ids && r.getLong(2) > r.getLong(1)) { "Invalid motion record" }
                        sql.execSQL("INSERT INTO samples VALUES(?,?,?,?,?,?)", Array<Any?>(6) { j -> if (r.isNull(j)) null else if (j < 4) r.getLong(j) else r.getDouble(j) })
                    }
                    sql.version = 1
                    sql.setTransactionSuccessful()
                } finally { sql.endTransaction() }
                motionWritten = true
            }
        }
        withContext(Dispatchers.IO) {
            BatteryStore(context).use { store ->
                val sql = store.writableDatabase
                sql.rawQuery("SELECT COUNT(*) FROM battery",null).use { it.moveToFirst(); require(it.getLong(0)==0L) { "Battery history must be empty" } }
                sql.beginTransaction()
                try {
                    for(i in 0 until battery.length()) { val r=battery.getJSONArray(i); sql.execSQL("INSERT INTO battery VALUES(?,?,?,?,?,?,?,?,?)", Array<Any?>(9){j -> if(r.isNull(j)) null else r.getLong(j)}) }
                    sql.setTransactionSuccessful()
                } finally { sql.endTransaction() }
                batteryWritten=true
            }
            val editor=ratingPrefs.edit()
            for(k in ratings.keys()) editor.putString(k,ratings.getString(k))
            require(editor.commit()) { "Rating restore failed" }
        }
        restoreEmpty(db, root)
    } catch (e: Exception) {
        withContext(Dispatchers.IO) {
            ratingPrefs.edit().clear().commit()
            if(batteryWritten) BatteryStore(context).use { it.writableDatabase.execSQL("DELETE FROM battery") }
            created.forEach { runCatching { context.contentResolver.delete(it, null, null) } }
            if (motionWritten) android.database.sqlite.SQLiteDatabase.openDatabase(motionPath.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("DELETE FROM samples") }
        }
        throw e
    }
    context.getSharedPreferences("motion", 0).edit().putFloat("stride", root.optDouble("motionStride", 0.75).toFloat()).putBoolean("enabled", root.optBoolean("motionEnabled")).apply()
}

@Composable
fun BackupPanel(database: ShiftDatabase) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    fun runTask(task: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { task(); message = "Completed successfully" }
            catch (e: Exception) { message = e.message ?: "Operation failed" }
            finally { busy = false }
        }
    }
    val json = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runTask {
            val data = fullSnapshot(database, context).toString()
            withContext(Dispatchers.IO) { requireNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(data) } }
        }
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) runTask {
            val data = csv(snapshot(database))
            withContext(Dispatchers.IO) { requireNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write("\uFEFF" + data) } }
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runTask {
            val data = withContext(Dispatchers.IO) { requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use { it.readText() } }
            restoreFull(database, context, JSONObject(data))
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("BACKUP & EXPORT", style = MaterialTheme.typography.titleMedium)
            Text("Full JSON backup includes referenced photos, motion, battery, ratings and private notes. End your shift first. Keep it secure.")
            OutlinedButton(enabled = !busy, onClick = { json.launch("ShiftTrack_${clock(System.currentTimeMillis(), "yyyyMMdd_HHmmss")}.json") }) { Text("Save Full Backup") }
            OutlinedButton(enabled = !busy, onClick = { csvLauncher.launch("ShiftTrack_${clock(System.currentTimeMillis(), "yyyyMMdd_HHmmss")}.csv") }) { Text("Export CSV") }
            OutlinedButton(enabled = !busy, onClick = { confirm = true }) { Text("Restore Backup") }
            Text("Restore is available only when history is empty. Existing history is never overwritten.")
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotBlank()) Text(message)
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Restore backup?") }, text = { Text("Only an empty history can be restored. Settings may be replaced.") }, confirmButton = { TextButton(onClick = { confirm = false; restore.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) { Text("Choose File") } }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
}
