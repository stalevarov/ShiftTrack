package com.bullet.shifttrack
import com.bullet.shifttrack.data.*
import com.bullet.shifttrack.domain.*
import org.junit.Test
import org.junit.Assert.*
class AnalyticsRegressionTest {
 private val shift = ShiftEntity(id=1,startTime=0,endTime=600000)
 private fun e(id:Long,t:Long,type:String,shiftId:Long=1,target:Long?=null)=EventEntity(id=id,shiftId=shiftId,timestamp=t,type=type,replacesEventId=target)
 @Test fun activityAndBreak() {
  val s=AnalyticsEngine.calculate(shift,listOf(e(1,0,"WAITING"),e(2,60000,"LOADING"),e(3,180000,"WAITING"),e(4,240000,"BREAK"),e(5,300000,"WAITING")))
  assertEquals(600000L,s.elapsed); assertEquals(540000L,s.netTime); assertEquals(120000L,s.physicalWork); assertEquals(1,s.completedCycles); assertEquals(s.elapsed,s.durations.values.sum()); assertEquals(s.elapsed,s.hourly.sumOf { it.durations.values.sum() })
 }
 @Test fun missingActivityIsUnknown() { val s=AnalyticsEngine.calculate(shift,emptyList()); assertEquals(600000L,s.durations.getValue(ActivityType.UNKNOWN)); assertEquals(0L,s.physicalWork) }
 @Test fun otherShiftExcluded() { val s=AnalyticsEngine.calculate(shift,listOf(e(1,0,"WAITING"),e(2,1000,"LOADING",2))); assertEquals(0L,s.physicalWork) }
 @Test fun correctionAndUndo() { val a=e(1,0,"WAITING"); val b=e(2,0,"LOADING",target=1); val c=e(3,0,"UNDO_CORRECTION",target=2); assertEquals(listOf(b),effectiveEvents(listOf(a,b))); assertEquals(listOf(a),effectiveEvents(listOf(a,b,c))) }
 @Test fun deleteAndRestore() { val a=e(1,0,"WAITING"); val b=e(2,0,"DELETE_EVENT",target=1); val c=e(3,0,"UNDO_CORRECTION",target=2); assertTrue(effectiveEvents(listOf(a,b)).isEmpty()); assertEquals(listOf(a),effectiveEvents(listOf(a,b,c))) }
 @Test fun productionAreaMass() { val p=ProductionEntity(shiftId=1,widthMm=1000.0,heightMm=2000.0,thicknessMm=6.0,quantity=3); val s=AnalyticsEngine.calculate(shift,emptyList(),listOf(p,p.copy(shiftId=2))); assertEquals(6.0,s.productionArea,0.00001); assertEquals(90.0,s.productionMass,0.00001); assertEquals(3,s.sheetCount) }
 @Test fun areaOnly() { val p=ProductionEntity(shiftId=1,widthMm=0.0,heightMm=0.0,thicknessMm=0.0,quantity=0,areaOverride=12.5); val s=AnalyticsEngine.calculate(shift,emptyList(),listOf(p)); assertEquals(12.5,s.productionArea,0.00001); assertEquals(0,s.sheetCount) }
 @Test fun activeIntervalNotCompleted() { val s=AnalyticsEngine.calculate(shift.copy(endTime=null),listOf(e(1,0,"LOADING")),now=60000); assertEquals(60000L,s.physicalWork); assertEquals(0,s.completedCycles); assertEquals(0L,s.averageLoading) }
}
