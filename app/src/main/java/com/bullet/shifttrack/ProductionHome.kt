package com.bullet.shifttrack

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import com.bullet.shifttrack.data.*
import kotlinx.coroutines.launch

@Composable
fun ProductionHome(db: ShiftDatabase, shifts: List<ShiftEntity>, active: ShiftEntity?, selectedId: Long?, onSelect: (Long)->Unit, onManual: (Long)->Unit, onAnalytics: (Long)->Unit) {
    Text("PRODUCTION", style=MaterialTheme.typography.titleLarge)
    val target=shifts.firstOrNull{it.id==selectedId} ?: active ?: shifts.firstOrNull()
    if(target==null){Text("Start a shift first.");return}
    var menu by remember{mutableStateOf(false)}
    Box {
        OutlinedButton(onClick={menu=true},modifier=Modifier.fillMaxWidth()){Text("${clock(target.startTime,"dd MMM yyyy HH:mm")} · Shift ${target.shiftName}${if(target.isTest) " · Test" else ""} ▾")}
        DropdownMenu(expanded=menu,onDismissRequest={menu=false}){shifts.forEach{sh->DropdownMenuItem(text={Text("${clock(sh.startTime,"dd MMM yyyy HH:mm")} · ${sh.shiftName}${if(sh.isTest) " · Test" else ""}")},onClick={onSelect(sh.id);menu=false})}}
    }
    key(target.id){
        val dao=db.dao();val scope=rememberCoroutineScope()
        val reports by remember{dao.observeReports(target.id)}.collectAsState(initial=emptyList())
        val items by remember{dao.observeProduction(target.id)}.collectAsState(initial=emptyList())
        val allItems by remember{dao.observeAllProduction(target.id)}.collectAsState(initial=emptyList())
        var overlapTarget by remember{mutableStateOf<ProductionEntity?>(null)}
        var manualEdit by remember{mutableStateOf<ProductionEntity?>(null)}
        var manualDelete by remember{mutableStateOf<ProductionEntity?>(null)}
        var mode by remember{mutableStateOf("Area only")}
        var showRows by remember{mutableStateOf(false)}
        var showReports by remember{mutableStateOf(false)}
        var reportId by remember{mutableStateOf<Long?>(null)}
        var remove by remember{mutableStateOf<ProductionReportEntity?>(null)}
        var message by remember{mutableStateOf("")}
        var busy by remember{mutableStateOf(false)}
        var undoId by remember{mutableStateOf<Long?>(null)}
        val view=androidx.compose.ui.platform.LocalView.current
        MetricPair("Sheets",items.sumOf{it.quantity}.toString(),"Area","%.2f m²".format(items.sumOf{it.area}))
        MetricPair("Known mass","%.2f kg".format(items.sumOf{it.mass}),"Records",items.size.toString())
        if(items.any{it.thicknessMm<=0}) Text("Mass incomplete: some thicknesses are unknown.")
        Text("ADD PRODUCTION",style=MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            listOf("Area only","Manual","Scan / JSON").forEach{m->FilterChip(selected=mode==m,onClick={mode=m},label={Text(m)})}
        }
        if(mode=="Scan / JSON") key(reportId){ProductionScanner(db,target,reportId,inline=true){}}
        else key(mode){InlineProductionEntry(mode=="Area only",busy){w,h,t,q,n,handling,area->
            busy=true;scope.launch{try{undoId=dao.insertProduction(ProductionEntity(shiftId=target.id,timestamp=target.endTime?:System.currentTimeMillis(),widthMm=w,heightMm=h,thicknessMm=t,quantity=q,workers=n,handling=handling,areaOverride=area));message="Production added";view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)}catch(e:Exception){message=e.message?:"Save failed"}finally{busy=false}}
        }}
        undoId?.let { id -> TextButton(enabled=!busy,onClick={busy=true;scope.launch{try{dao.deleteManualProduction(id);undoId=null;message="Last addition undone"}catch(e:Exception){message=e.message?:"Undo failed"}finally{busy=false}}}){Text("Undo last addition")} }
        if(reports.any{it.confirmed}) Text("Manual entries are excluded unless explicitly marked additional. Review overlap after every scan.")
        TextButton(onClick={showRows=!showRows}){Text(if(showRows) "Hide production rows" else "All production rows (${allItems.size})")}
        if(allItems.isEmpty()) Text("No production rows.")
        (if(showRows) allItems else allItems.takeLast(3)).forEach { item ->
            val counted=items.any{it.id==item.id}
            Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
                Text(if(item.reportId==null) "Manual · ${clock(item.timestamp)}" else "Report #${item.reportId} · ${item.note}")
                Text("${item.quantity} sheets · ${item.widthMm} × ${item.heightMm} mm")
                Text("%.2f m² · %.2f kg".format(item.area,item.mass))
                Text(if(counted) "Included in totals" else "Excluded to avoid overlap with reports")
                if(item.reportId==null && reports.any{it.confirmed}) TextButton(enabled=!busy,onClick={overlapTarget=item}){Text(if(item.note=="[additional production]") "Mark as covered by scan" else "Count as additional") }
                Row {
                    TextButton(enabled=!busy,onClick={if(item.reportId==null)manualEdit=item else {reportId=item.reportId;mode="Scan / JSON"}}){Text("Edit")}
                    if(item.reportId==null) TextButton(enabled=!busy,onClick={manualDelete=item}){Text("Delete")}
                }
            }}
        }
        overlapTarget?.let { item -> AlertDialog(onDismissRequest={overlapTarget=null},title={Text("Change production coverage?")},text={Text(if(item.note=="[additional production]") "Exclude this manual entry when a confirmed report exists." else "Count this entry in addition to the scan only if the scanned report does not include it. Review again after later scans.")},confirmButton={TextButton(onClick={overlapTarget=null;busy=true;scope.launch{try{dao.updateProduction(item.copy(note=if(item.note=="[additional production]") "" else "[additional production]"));message="Coverage updated"}catch(e:Exception){message=e.message?:"Update failed"}finally{busy=false}}}){Text("Confirm")}},dismissButton={TextButton(onClick={overlapTarget=null}){Text("Cancel")}}) }
        manualEdit?.let { item -> ProductionDialog(onDismiss={manualEdit=null},initial=item,onSave={w,h,t,q,n,handling,area->
            manualEdit=null;busy=true;scope.launch{try{dao.updateProduction(item.copy(widthMm=w,heightMm=h,thicknessMm=t,quantity=q,workers=n,handling=handling,areaOverride=area));message="Row updated"}catch(e:Exception){message=e.message?:"Update failed"}finally{busy=false}}
        }) }
        manualDelete?.let { item -> AlertDialog(onDismissRequest={manualDelete=null},title={Text("Delete manual row?")},text={Text("This permanently removes the selected manual record.")},confirmButton={TextButton(onClick={manualDelete=null;busy=true;scope.launch{try{dao.deleteManualProduction(item.id);message="Row deleted"}catch(e:Exception){message=e.message?:"Delete failed"}finally{busy=false}}}){Text("Delete")}},dismissButton={TextButton(onClick={manualDelete=null}){Text("Cancel")}}) }
        TextButton(onClick={showReports=!showReports}){Text(if(showReports) "Hide import history" else "Import history (${reports.size})")}
        if(showReports){
        if(reports.isEmpty()) Text("No reports for this shift.")
        reports.forEach{r->Card(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){
            Text("Report #${r.id} · ${if(r.confirmed) "Confirmed" else "Draft"}")
            val lines=items.filter{it.reportId==r.id}
            if(r.confirmed) Text("${lines.sumOf{it.quantity}} sheets · %.2f m²".format(lines.sumOf{it.area}))
            Row{TextButton(enabled=!busy,onClick={reportId=r.id;mode="Scan / JSON"}){Text("Open / Edit")};TextButton(enabled=!busy,onClick={remove=r}){Text("Delete")}}
        }}}
        }
        TextButton(onClick={onAnalytics(target.id)}){Text("View Shift Analytics")}
        if(message.isNotBlank()) Text(message)
        remove?.let{r->AlertDialog(onDismissRequest={remove=null},title={Text("Delete report?")},text={Text("Report and its production rows will be permanently removed. The original photo remains on the phone. Totals will update; manual entries return if no confirmed reports remain.")},confirmButton={TextButton(onClick={remove=null;busy=true;scope.launch{try{db.withTransaction{dao.clearReportProduction(r.id);dao.deleteReport(r.id)};message="Report deleted"}catch(e:Exception){message=e.message?:"Delete failed"}finally{busy=false}}}){Text("Delete")}},dismissButton={TextButton(onClick={remove=null}){Text("Cancel")}})}
    }
}

@Composable
private fun InlineProductionEntry(areaOnly:Boolean,busy:Boolean,onSave:(Double,Double,Double,Int,Int,String,Double?)->Unit){
    var w by remember{mutableStateOf("")};var h by remember{mutableStateOf("")};var t by remember{mutableStateOf("6")};var q by remember{mutableStateOf("1")};var n by remember{mutableStateOf("2")};var a by remember{mutableStateOf("")};var handling by remember{mutableStateOf("MANUAL")}
    fun number(s:String)=s.replace(',','.').toDoubleOrNull()?.takeIf{it.isFinite()&&it>0}?:0.0
    val area=if(areaOnly)number(a) else number(w)*number(h)*(q.toIntOrNull()?:0)/1000000.0
    if(areaOnly){NumberField("Area (m²)",a){a=it};Text("Quantity and mass unknown")}
    else {
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Box(Modifier.weight(1f)){NumberField("Width mm",w){w=it}};Box(Modifier.weight(1f)){NumberField("Height mm",h){h=it}}}
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){Box(Modifier.weight(1f)){NumberField("Thickness mm",t){t=it}};Box(Modifier.weight(1f)){NumberField("Quantity",q){q=it}}}
        NumberField("Workers",n){n=it}
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf("MANUAL","CRANE").forEach{v->FilterChip(selected=handling==v,onClick={handling=v},label={Text(v)})}}
        Text("%.2f m² · %.2f kg".format(area,area*number(t)*2.5))
    }
    Button(enabled=!busy&&area.isFinite()&&area>0&&(areaOnly||(number(t)>0&&(n.toIntOrNull()?:0)>0&&(q.toIntOrNull()?:0)>0)),onClick={if(areaOnly)onSave(0.0,0.0,0.0,0,2,"UNKNOWN",area)else onSave(number(w),number(h),number(t),q.toInt(),n.toInt(),handling,null);a="";q="1"},modifier=Modifier.fillMaxWidth()){Text(if(areaOnly)"Add Area" else "Add Glass")}
}
