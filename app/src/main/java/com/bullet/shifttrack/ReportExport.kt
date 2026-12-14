package com.bullet.shifttrack

import android.graphics.Paint
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.database.sqlite.SQLiteDatabase
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.bullet.shifttrack.data.*
import com.bullet.shifttrack.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.time.*
import org.json.JSONObject
import java.util.Locale

private val reportSections = listOf("Overview", "Production", "Workload", "Motion", "Body", "Notes", "Rating", "Correlation", "Trends", "Battery")
private fun reportNum(n: Double) = String.format(Locale.US,"%.2f",n)
private fun reportHours(n: Long) = reportNum(n / 3600000.0) + " h"
private fun reportDate(n: Long) = Instant.ofEpochMilli(n).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()

@Composable
fun ReportExportPanel(db: ShiftDatabase, preferredShiftId: Long? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shifts by db.dao().observeShifts().collectAsState(initial=emptyList())
    val eligible = shifts.filter { !it.isTest && it.endTime != null && it.deletedAt == null }.sortedByDescending { it.startTime }
    var period by remember { mutableStateOf("Selected shift") }
    var selectedId by remember { mutableStateOf(preferredShiftId) }
    val selected = eligible.firstOrNull { it.id == selectedId } ?: eligible.firstOrNull()
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    val sections = remember { mutableStateListOf<String>().apply { addAll(reportSections) } }
    var expanded by remember { mutableStateOf(false) }
    var charts by remember { mutableStateOf(true) }
    var tables by remember { mutableStateOf(true) }
    var rawAppendix by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf<java.io.File?>(null) }
    var showActions by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val file = ready
        if (uri != null && file != null) scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri,"w")?.use { out -> file.inputStream().use { it.copyTo(out) } } ?: error("Cannot open destination") }
                message = "PDF saved"
            } catch (e: Exception) { message = "Save failed: ${e.message}" } finally { busy = false }
        }
    }
    fun openOrShare(share: Boolean) {
        try {
            val file = ready ?: return
            val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".reports", file)
            val intent = android.content.Intent(if (share) android.content.Intent.ACTION_SEND else android.content.Intent.ACTION_VIEW)
            if (share) { intent.type = "application/pdf"; intent.putExtra(android.content.Intent.EXTRA_STREAM, uri) }
            else intent.setDataAndType(uri, "application/pdf")
            intent.clipData = android.content.ClipData.newRawUri("PDF", uri)
            intent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(android.content.Intent.createChooser(intent, if (share) "Share PDF" else "Open PDF"))
        } catch (e: Exception) { message = "Cannot open or share PDF: ${e.message}" }
    }
    Text("Reports", style=MaterialTheme.typography.titleLarge)
    Text("Export your work statistics")
    var periodMenu by remember { mutableStateOf(false) }
    var shiftMenu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Report period")
            Box {
                OutlinedButton(onClick={periodMenu=true}, modifier=Modifier.fillMaxWidth(), enabled=!busy) { Text(period) }
                DropdownMenu(periodMenu,{periodMenu=false}) {
                    listOf("Selected shift","Latest shift","Last 7 days","Last 30 days","This month","This year","Custom period","All shifts").forEach { p -> DropdownMenuItem(text={Text(p)},onClick={period=p;periodMenu=false}) }
                }
            }
            if (period == "Selected shift") {
                Box {
                    OutlinedButton(onClick={shiftMenu=true},modifier=Modifier.fillMaxWidth(),enabled=!busy && eligible.isNotEmpty()) { Text(selected?.let { "${reportDate(it.startTime)} · Shift #${it.id}" } ?: "No completed shifts") }
                    DropdownMenu(shiftMenu,{shiftMenu=false}) { eligible.forEach { s -> DropdownMenuItem(text={Text("${reportDate(s.startTime)} · Shift #${s.id}")},onClick={selectedId=s.id;shiftMenu=false}) } }
                }
            }
            if (period == "Custom period") {
                OutlinedTextField(from,{from=it},label={Text("From YYYY-MM-DD")})
                OutlinedTextField(to,{to=it},label={Text("To YYYY-MM-DD")})
            }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text(if(sections.size==reportSections.size && charts && tables) "Full Report" else "Custom Report",style=MaterialTheme.typography.titleMedium)
            Text("${sections.size} of ${reportSections.size} sections included")
            TextButton(onClick={expanded=!expanded}) { Text(if(expanded) "Hide customization" else "Customize report") }
            if (expanded) {
                TextButton(onClick={if(sections.size==reportSections.size) sections.clear() else {sections.clear();sections.addAll(reportSections)}}) { Text(if(sections.size==reportSections.size) "Clear all" else "Select all") }
                reportSections.forEach { s -> Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) { Checkbox(s in sections,{if(it) sections.add(s) else sections.remove(s)});Text(s) } }
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) { Checkbox(charts,{charts=it});Text("Charts & diagrams") }
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) { Checkbox(tables,{tables=it});Text("Detailed tables") }
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) { Checkbox(rawAppendix,{rawAppendix=it});Text("Include raw event appendix") }
            }
        }
    }
    Text("Completed work shifts only. Full reports include personal notes and health ratings.",style=MaterialTheme.typography.bodySmall)
    Button(enabled=!busy && sections.isNotEmpty() && eligible.isNotEmpty(),modifier=Modifier.fillMaxWidth(),onClick={
        try {
            val today=LocalDate.now(java.time.ZoneId.systemDefault())
            val chosen=when(period){
                "Latest shift"->eligible.take(1)
                "Selected shift"->eligible.filter{it.id==selected?.id}
                "Last 7 days","Last 30 days"->eligible.filter{LocalDate.parse(reportDate(it.startTime)) in today.minusDays(if(period=="Last 7 days")6 else 29)..today}
                "This month"->eligible.filter{LocalDate.parse(reportDate(it.startTime)).let{d->d.year==today.year && d.month==today.month}}
                "This year"->eligible.filter{LocalDate.parse(reportDate(it.startTime)).year==today.year}
                "Custom period"->{val a=LocalDate.parse(from);val b=LocalDate.parse(to);require(a<=b);eligible.filter{LocalDate.parse(reportDate(it.startTime)) in a..b}}
                else->eligible
            }
            require(chosen.isNotEmpty()){ "No completed shifts selected" }
            val included=sections.toSet();val drawCharts=charts;val drawTables=tables;val appendix=rawAppendix
            busy=true;message="";showActions=false
            scope.launch {
                try {
                    ready=withContext(Dispatchers.IO) {
                        val dir=java.io.File(context.cacheDir,"reports").apply{mkdirs()}
                        val file=java.io.File(dir,"ShiftTrack_${reportDate(chosen.last().startTime)}_${System.currentTimeMillis()}.pdf")
                        try { file.outputStream().use { buildShiftPdf(context,db,chosen,included,it,drawCharts,drawTables,appendix) };file } catch(e:Exception){file.delete();throw e}
                    }
                    showActions=true
                } catch(e:Exception){message="Export failed: ${e.message}"} finally {busy=false}
            }
        } catch(e:Exception){busy=false;message=e.message ?: "Invalid selection"}
    }) { Text(if(busy) "Working..." else "Generate PDF") }
    if(message.isNotBlank()) Text(message)
    if(ready!=null && !showActions) TextButton(onClick={showActions=true}) { Text("Last generated PDF") }
    if(showActions) AlertDialog(onDismissRequest={showActions=false},title={Text("Report ready")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(ready?.name.orEmpty(),style=MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick={openOrShare(false)},modifier=Modifier.fillMaxWidth()) { Text("Open") }
            OutlinedButton(onClick={ready?.let{launcher.launch(it.name)}},modifier=Modifier.fillMaxWidth(),enabled=!busy) { Text("Save") }
            OutlinedButton(onClick={openOrShare(true)},modifier=Modifier.fillMaxWidth()) { Text("Share") }
        }
    },confirmButton={TextButton(onClick={showActions=false}){Text("Close")}})
}

private fun buildShiftPdf(c:Context,db:ShiftDatabase,shifts:List<ShiftEntity>,sections:Set<String>,out:java.io.OutputStream, charts:Boolean, tables:Boolean, appendix:Boolean)=runBlocking {
    val pdf=PdfDocument(); val paint=Paint(Paint.ANTI_ALIAS_FLAG); var page:PdfDocument.Page?=null;var y=0f;var number=0
    val bg=Color.rgb(16,21,27);val card=Color.rgb(29,39,49);val ink=Color.rgb(229,237,245);val muted=Color.rgb(156,174,191);val green=Color.rgb(105,214,160);val grid=Color.rgb(52,65,77)
    fun next(){page?.let{pdf.finishPage(it)};page=pdf.startPage(PdfDocument.PageInfo.Builder(595,842,++number).create());y=58f;page!!.canvas.drawColor(bg);paint.color=muted;paint.textSize=10f;page!!.canvas.drawText("SHIFTTRACK / ANALYTICS",40f,30f,paint);page!!.canvas.drawText("$number",540f,815f,paint);page!!.canvas.drawText("SECONDHAND TOOLS | Designed & developed in Ireland",40f,815f,paint)}
    fun line(s:String,heading:Boolean=false){if(s.isBlank())return;if(heading){if(y>690)next();y+=12f;paint.color=card;page!!.canvas.drawRoundRect(32f,y-19,563f,y+12,6f,6f,paint)};for(part in s.split('\n')){var rest=part;do{if(y>780)next();paint.textSize=if(heading)17f else 11f;paint.color=if(heading)green else ink;paint.typeface=if(heading)android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT;val n=paint.breakText(rest,true,515f,null).coerceAtLeast(1).coerceAtMost(rest.length);page!!.canvas.drawText(rest.take(n),40f,y,paint);y+=if(heading)32f else 17f;rest=rest.drop(n)}while(rest.isNotEmpty())};paint.typeface=android.graphics.Typeface.DEFAULT}
    fun bar(label:String,value:Double,max:Double,color:Int){
        if(y>730)next();line(label);paint.color=grid;page!!.canvas.drawRoundRect(40f,y,555f,y+9f,4f,4f,paint);paint.color=color;page!!.canvas.drawRoundRect(40f,y,40f+515f*(value/max.coerceAtLeast(0.0001)).coerceIn(0.0,1.0).toFloat(),y+9f,4f,4f,paint);y+=22f
    }
    fun bodyMap(regions:JSONObject){
        if(y>520)next(); val top=y; val scale=0.65f
        for(back in listOf(false,true)){
            val left=if(back)330f else 95f
            lineBody@ for(z in reportBodyZones(back)){
                val path=android.graphics.Path();z.points.forEachIndexed{i,p->if(i==0)path.moveTo(left+p.first*scale,top+p.second*scale)else path.lineTo(left+p.first*scale,top+p.second*scale)};path.close()
                val v=if(regions.has(z.name)&&!regions.isNull(z.name))regions.optInt(z.name)else -1
                paint.color=when(v){-1->Color.LTGRAY;0->Color.rgb(110,125,135);in 1..3->Color.rgb(105,214,160);in 4..6->Color.rgb(230,182,92);in 7..8->Color.rgb(229,139,96);else->Color.rgb(239,119,119)}
                page!!.canvas.drawPath(path,paint)
            }
            paint.color=ink;paint.textSize=10f;page!!.canvas.drawText(if(back)"Back" else "Front",left+60f,top+235f,paint)
        };y=top+250f;line("Light grey: unrated; dark grey: 0; green 1–3; amber 4–6; orange 7–8; red 9–10")
    }
    fun telemetry(file:String,table:String,id:Long):List<Map<String,String?>> {val f=c.getDatabasePath(file);if(!f.exists())return emptyList();return SQLiteDatabase.openDatabase(f.path,null,SQLiteDatabase.OPEN_READONLY).use{d->d.rawQuery("SELECT * FROM $table WHERE shift=?",arrayOf(id.toString())).use{q->buildList{while(q.moveToNext())add(q.columnNames.mapIndexed{i,k->k to if(q.isNull(i))null else q.getString(i)}.toMap())}}}}
    fun metric(label:String,value:String){if(y>740)next();paint.color=card;page!!.canvas.drawRoundRect(32f,y-13,563f,y+21,5f,5f,paint);paint.color=muted;paint.textSize=10f;page!!.canvas.drawText(label,42f,y+5,paint);paint.color=ink;paint.textSize=14f;paint.typeface=android.graphics.Typeface.DEFAULT_BOLD;val w=paint.measureText(value);page!!.canvas.drawText(value,553f-w,y+5,paint);paint.typeface=android.graphics.Typeface.DEFAULT;y+=39f}
    fun plot(label:String,points:List<Pair<Long,Double>>, ceiling:Double?=null, gap:Long=Long.MAX_VALUE, floor:Double=0.0){
        if(!charts || points.isEmpty())return
        if(y>590)next()
        line(label,true)
        val sorted=points.sortedBy{it.first};val start=sorted.first().first;val span=(sorted.last().first-start).coerceAtLeast(1L).toDouble()
        val max=(ceiling?:sorted.maxOf{it.second}).coerceAtLeast(floor+0.001);val top=y+8;val bottom=top+120
        paint.color=grid;page!!.canvas.drawLine(65f,bottom,550f,bottom,paint);page!!.canvas.drawLine(65f,top,65f,bottom,paint)
        paint.textSize=9f;for(i in 0..4){val yy=bottom-(bottom-top)*i/4;paint.color=grid;page!!.canvas.drawLine(65f,yy,550f,yy,paint);paint.color=muted;page!!.canvas.drawText(reportNum(floor+(max-floor)*i/4),34f,yy,paint)}
        paint.color=green;paint.strokeWidth=1.5f
        var previous:Pair<Float,Float>?=null;var last=start
        sorted.forEach{(t,v)->val x=65f+485f*((t-start)/span).toFloat();val py=bottom-120f*((v-floor)/(max-floor)).coerceIn(0.0,1.0).toFloat();previous?.let{if(t-last<=gap)page!!.canvas.drawLine(it.first,it.second,x,py,paint)};page!!.canvas.drawCircle(x,py,1.5f,paint);previous=x to py;last=t}
        paint.color=muted;for(i in 0..4){page!!.canvas.drawText(clock(start+(span*i/4).toLong(),"HH:mm"),65f+475f*i/4-10f,bottom+13,paint)};y=bottom+30
    }
    fun regionsOf(item:PhysicalConditionEntity):Map<String,Int>{val r=runCatching{JSONObject(item.note).optJSONObject("regions")}.getOrNull()?:return mapOf("Lower back" to item.lowerBack,"Upper back" to item.upperBack);return r.keys().asSequence().filter{!r.isNull(it)}.associateWith{r.optInt(it).coerceIn(0,10)}}
    try {
        next();line("Shift Performance Report",true);line("${shifts.size} completed shifts | ${java.time.ZoneId.systemDefault().id}")
        val dao=db.dao();val ordered=shifts.sortedBy{it.startTime};val stats=ordered.map{s->AnalyticsEngine.calculate(s,dao.getEvents(s.id),dao.observeProduction(s.id).first())}
        if("Overview" in sections){line("Overview",true);metric("Total duration",formatDuration(stats.sumOf{it.elapsed}));metric("Completed cycles",stats.sumOf{it.completedCycles}.toString());metric("Processed area",reportNum(stats.sumOf{it.productionArea})+" m²");metric("Sheets",stats.sumOf{it.sheetCount}.toString());metric("Estimated known mass",reportNum(stats.sumOf{it.productionMass}/1000)+" t");metric("Recorded physical work",formatDuration(stats.sumOf{it.physicalWork}))}
        if("Trends" in sections && stats.size>1){line("Trends",true);if(stats.size<2)line("Select multiple shifts for period comparison.")else{val total=stats.sumOf{it.elapsed};metric("Area per shift hour",if(total>0)reportNum(stats.sumOf{it.productionArea}*3600000/total)+" m²/h" else "Unavailable");ordered.zip(stats).forEach{(s,st)->val label="${reportDate(s.startTime)} #${s.id}";if(charts)bar("$label | ${reportNum(st.productionArea)} m²",st.productionArea,stats.maxOf{it.productionArea},green)else line("$label | ${reportNum(st.productionArea)} m²");if(tables)line("${formatDuration(st.elapsed)} | ${st.sheetCount} sheets | ${st.completedCycles} cycles")}}}
        for((index,s) in ordered.withIndex()){
            val st=stats[index];val events=dao.getEvents(s.id);val prod=dao.observeProduction(s.id).first();val end=s.endTime?:s.startTime
            if(index>0)next();line("${reportDate(s.startTime)} / Shift #${s.id}",true);line("${clock(s.startTime)} to ${clock(end)}");line("Scheduled: ${s.scheduledStart} to ${s.scheduledEnd}")
            if("Production" in sections){line("Production",true);metric("Processed area",reportNum(st.productionArea)+" m²");metric("Sheets",st.sheetCount.toString());metric("Estimated known mass",reportNum(st.productionMass)+" kg");metric("Area per shift hour",if(st.elapsed>0)reportNum(st.productionArea*3600000/st.elapsed)+" m²/h" else "Unavailable");metric("Area with unknown thickness",reportNum(prod.filter{it.thicknessMm<=0}.sumOf{it.area})+" m²");if(tables)prod.forEach{line("${it.quantity.takeIf{q->q>0}?.toString()?:"Unknown"} sheets | ${if(it.widthMm>0&&it.heightMm>0)"${it.widthMm} x ${it.heightMm} mm" else "Size unavailable"} | ${if(it.thicknessMm>0)"${it.thicknessMm} mm" else "Thickness unavailable"} | ${reportNum(it.area)} m²")}}
            if("Workload" in sections){line("Workload",true);metric("Net shift time",formatDuration(st.netTime));metric("Physical work",formatDuration(st.physicalWork));metric("Total activity",formatDuration(st.totalActivity));metric("Cycles",st.completedCycles.toString());metric("Loading avg / median / max",listOf(st.averageLoading,st.medianLoading,st.longestLoading).joinToString(" / "){formatDuration(it)});metric("Waiting avg / median / max",listOf(st.averageWaiting,st.medianWaiting,st.longestWaiting).joinToString(" / "){formatDuration(it)});st.durations.filterValues{it>0}.forEach{(k,v)->val label="${k.label}: ${formatDuration(v)} (${reportNum(v*100.0/st.elapsed.coerceAtLeast(1))}%)";if(charts)bar(label,v.toDouble(),st.elapsed.toDouble(),Color.rgb(85,157,229))else line(label)};if(charts){if(y>690)next();line("Activity timeline",true);val palette=mapOf(ActivityType.LOADING to green,ActivityType.WAITING to Color.rgb(230,182,92),ActivityType.AUXILIARY to Color.rgb(85,157,229),ActivityType.BREAK to muted);st.intervals.forEach{a->paint.color=palette[a.type]?:Color.rgb(179,157,219);val x=40f+515f*((a.start-s.startTime).toDouble()/st.elapsed.coerceAtLeast(1)).toFloat();val z=40f+515f*((a.end-s.startTime).toDouble()/st.elapsed.coerceAtLeast(1)).toFloat();page!!.canvas.drawRect(x,y,z,y+22,paint)};y+=35;line("Green: loading | Amber: waiting | Blue: auxiliary | Grey: break | Purple: other")};line("Hourly physical work",true);st.hourly.forEach{h->val v=(h.durations[ActivityType.LOADING]?:0L)+(h.durations[ActivityType.AUXILIARY]?:0L);if(charts)bar("${h.label}: ${formatDuration(v)}",v.toDouble(),(h.end-h.start).toDouble(),green)else line("${h.label}: ${formatDuration(v)}")}}
            val m=if("Motion" in sections||"Correlation" in sections)telemetry("motion.db","samples",s.id).filter{val a=it["start"]?.toLongOrNull();val b=it["end"]?.toLongOrNull();a!=null&&b!=null&&a>=s.startTime&&b<=end&&b>a}.sortedBy{it["start"]?.toLongOrNull()}else emptyList()
            var lastEnd=s.startTime;val clean=m.filter{val a=it["start"]!!.toLong();if(a<lastEnd)false else{lastEnd=it["end"]!!.toLong();true}}
            val valid=clean.filter{it["rms"]?.toDoubleOrNull()?.let{v->v.isFinite()&&v>=0}==true};val coverage=valid.sumOf{it["end"]!!.toLong()-it["start"]!!.toLong()};val steps=clean.mapNotNull{it["steps"]?.toLongOrNull()?.takeIf{v->v>=0}}
            val bins=valid.groupBy{(it["start"]!!.toLong()-s.startTime)/900000}.toSortedMap().map{(k,v)->s.startTime+k*900000 to v.map{it["rms"]!!.toDouble()}.average()}
            if("Motion" in sections){line("Motion",true);metric("Steps",if(steps.isEmpty())"Unavailable" else steps.sum().toString());metric("Estimated distance",if(steps.isEmpty())"Unavailable" else reportNum(steps.sum()*c.getSharedPreferences("motion",0).getFloat("stride",0.75f)/1000.0)+" km (current step length)");metric("Measured coverage",formatDuration(coverage));metric("Moving time",formatDuration(valid.filter{it["rms"]!!.toDouble()>=0.35}.sumOf{it["end"]!!.toLong()-it["start"]!!.toLong()}));plot("Movement intensity (15 min mean RMS, m/s²)",bins,gap=900000);var cumulative=0.0;plot("Cumulative recorded steps",clean.mapNotNull{r->r["steps"]?.toLongOrNull()?.takeIf{it>=0}?.let{cumulative+=it;r["start"]!!.toLong() to cumulative}});metric("Unmeasured time",formatDuration((st.elapsed-coverage).coerceAtLeast(0)));metric("Low movement time",formatDuration(valid.filter{it["rms"]!!.toDouble()<0.35}.sumOf{it["end"]!!.toLong()-it["start"]!!.toLong()}));plot("Rotation RMS (rad/s)",clean.groupBy{(it["start"]!!.toLong()-s.startTime)/900000}.toSortedMap().mapNotNull{(k,v)->val a=v.mapNotNull{it["gyro"]?.toDoubleOrNull()?.takeIf{g->g.isFinite()&&g>=0}};if(a.isEmpty())null else s.startTime+k*900000 to a.average()},gap=900000);plot("Steps per 15 min",clean.groupBy{(it["start"]!!.toLong()-s.startTime)/900000}.toSortedMap().mapNotNull{(k,v)->val a=v.mapNotNull{it["steps"]?.toLongOrNull()?.takeIf{n->n>=0}};if(a.isEmpty())null else s.startTime+k*900000 to a.sum().toDouble()},gap=900000);line("Phone movement is not a direct measure of physical effort.")}
            val body=if("Body" in sections||"Correlation" in sections)dao.observeCondition(s.id).first().sortedBy{it.timestamp}else emptyList()
            if("Body" in sections){line("Body condition",true);if(body.isEmpty())line("No observations")else{val latest=body.last();metric("Latest recorded fatigue", "${latest.fatigue}/10 at ${clock(latest.timestamp)}");metric("Peak recorded fatigue","${body.maxOf{it.fatigue}}/10");if(charts)bodyMap(JSONObject(regionsOf(latest)));plot("Fatigue progression (0–10)",body.map{it.timestamp to it.fatigue.toDouble()},10.0);if(tables){line("Region | First rated / Latest recorded / Peak");val maps=body.map{regionsOf(it)};maps.flatMap{it.keys}.distinct().sorted().forEach{k->val v=maps.mapNotNull{it[k]};line("$k | ${v.first()} / ${maps.last()[k]?.toString()?:"Unrated"} / ${v.maxOrNull()}")}};body.map{runCatching{JSONObject(it.note).optString("note")}.getOrDefault(it.note)}.filter{it.isNotBlank()}.distinct().forEach{line(it)}}}
            if("Notes" in sections){line("Notes",true);val notes=effectiveEvents(events).filter{it.type=="NOTE"};if(notes.isEmpty())line("No notes");notes.forEach{n->line("${clock(n.timestamp)} | ${st.intervals.firstOrNull{n.timestamp>=it.start&&n.timestamp<it.end}?.type?.label?:"Unknown"}: ${n.note}")}}
            if("Rating" in sections){
                val prefs=c.getSharedPreferences("shift_ratings",0)
                val j=runCatching{JSONObject(prefs.getString(s.id.toString(),null)?:"{}")}.getOrElse{JSONObject()}
                val names=listOf("Physical workload","Mental stress","Physical fatigue","Work organization","Overall satisfaction")
                if((0..4).any{ratingValue(j,it)!=null}){
                    line("Shift rating",true)
                    listOf(4,0,1,2,3).forEach{i->val v=ratingValue(j,i);if(v!=null&&charts)bar("${names[i]}: $v/10",v.toDouble(),10.0,ratingTint(i,v).toInt())else metric(names[i],v?.let{"$it/10"}?:"Not rated")}
                    ratingProfile(j)?.let{values->if(charts){
                        if(y>540)next();line("Shift experience profile",true)
                        val cx=297f;val cy=y+91f;val radius=75f
                        fun polygon(f:(Int)->Float)=android.graphics.Path().apply{repeat(5){i->val a=i*2*Math.PI/5-Math.PI/2;val x=cx+(kotlin.math.cos(a)*radius*f(i)).toFloat();val yy=cy+(kotlin.math.sin(a)*radius*f(i)).toFloat();if(i==0)moveTo(x,yy)else lineTo(x,yy)};close()}
                        paint.style=Paint.Style.STROKE;paint.strokeWidth=1f;paint.color=grid;repeat(5){k->page!!.canvas.drawPath(polygon{(k+1)/5f},paint)}
                        val p=polygon{values[it]/10f};paint.style=Paint.Style.FILL;paint.color=Color.argb(55,105,214,160);page!!.canvas.drawPath(p,paint);paint.style=Paint.Style.STROKE;paint.strokeWidth=2f;paint.color=green;page!!.canvas.drawPath(p,paint);paint.style=Paint.Style.FILL;y+=180f
                        line("Clockwise from top: workload comfort, mental comfort, energy, organization, satisfaction.");line("First three axes = 10 minus original rating; higher is better.")
                    }}
                    line(j.optString("comment"))
                }
                if(s.id==shifts.last().id && shifts.size>1){
                    val history=shifts.sortedBy{it.startTime}.map{it to runCatching{JSONObject(prefs.getString(it.id.toString(),null)?:"{}")}.getOrElse{JSONObject()}}
                    if(history.any{(_,a)->(0..4).any{ratingValue(a,it)!=null}}){
                        line("Rating trends / selected report period",true)
                        names.forEachIndexed{i,n->val points=history.mapNotNull{(h,a)->ratingValue(a,i)?.let{h.startTime to it.toDouble()}};if(points.isNotEmpty()){metric(n,"${reportNum(points.map{it.second}.average())}/10 (n=${points.size})");plot(n,points,10.0)}}
                    }
                }
            }
            if("Correlation" in sections){line("Combined indicators",true);metric("Area per physical work hour",if(st.physicalWork>0)reportNum(st.productionArea*3600000/st.physicalWork)+" m²/h" else "Unavailable");if(tables)st.hourly.forEach{h->val v=valid.filter{it["start"]!!.toLong() in h.start until h.end};val rms=v.map{it["rms"]!!.toDouble()};val physical=(h.durations[ActivityType.LOADING]?:0L)+(h.durations[ActivityType.AUXILIARY]?:0L);line("${h.label} | physical ${formatDuration(physical)} | RMS ${if(rms.isEmpty())"Unavailable" else reportNum(rms.average())} | fatigue ${body.lastOrNull{it.timestamp<h.end}?.fatigue?.toString()?:"Unrated"}")};line("Production entry time is not verified processing time. No causal inference.")}
            if("Battery" in sections){line("Battery",true);val b=telemetry("battery.db","battery",s.id).mapNotNull{r->val t=r["time"]?.toLongOrNull();val v=r["level"]?.toDoubleOrNull();if(t!=null&&v!=null&&t in s.startTime..end&&v in 0.0..100.0)t to v else null}.sortedBy{it.first};if(b.isEmpty())line("Unavailable")else{metric("First / last recorded charge","${b.first().second}% / ${b.last().second}%");val hours=(b.last().first-b.first().first)/3600000.0;metric("Net charge change per observed hour",if(hours>0)reportNum((b.last().second-b.first().second)/hours)+" percentage points/h" else "Unavailable");plot("Battery charge (%)",b,100.0,120000);val temp=telemetry("battery.db","battery",s.id).mapNotNull{r->val t=r["time"]?.toLongOrNull();val v=r["temp"]?.toDoubleOrNull();if(t!=null&&v!=null&&v!=-999.0&&t in s.startTime..end)t to v/10 else null};plot("Battery temperature (°C)",temp,gap=120000,floor=(temp.minOfOrNull{it.second}?:0.0)-1.0);val rows=telemetry("battery.db","battery",s.id).filter{it["time"]?.toLongOrNull()?.let{t->t in s.startTime..end}==true}.sortedBy{it["time"]!!.toLong()};val pairs=rows.zipWithNext().filter{(a,z)->z["time"]!!.toLong()-a["time"]!!.toLong() in 1L..120000L};for((key,label) in listOf("screen" to "Screen on (sampled)","charging" to "Charging (sampled)","saver" to "Power saving (sampled)")){metric(label,if(pairs.isEmpty())"Unavailable" else formatDuration(pairs.filter{it.first[key]=="1"}.sumOf{it.second["time"]!!.toLong()-it.first["time"]!!.toLong()}))};metric("Last process memory",rows.lastOrNull()?.get("pss")?.toDoubleOrNull()?.let{reportNum(it/1024)+" MiB PSS"}?:"Unavailable");metric("Last process CPU time",rows.lastOrNull()?.get("cpu")?.toDoubleOrNull()?.let{reportNum(it/1000)+" s since process start"}?:"Unavailable");line("Whole device, not app-specific energy.")}}
            if(appendix){line("Raw activity appendix",true);st.intervals.forEach{line("${clock(it.start)} to ${clock(it.end)} ${it.type.label} (${it.source})")}}
        }
        page?.let{pdf.finishPage(it)};page=null;pdf.writeTo(out)
    }finally{page?.let{runCatching{pdf.finishPage(it)}};pdf.close()}
}
