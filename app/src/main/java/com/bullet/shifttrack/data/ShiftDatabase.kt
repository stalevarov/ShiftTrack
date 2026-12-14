package com.bullet.shifttrack.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "shifts")
data class ShiftEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val company: String = "",
    val employeeId: String = "",
    val shiftName: String = "Default",
    val scheduledStart: String = "09:00",
    val scheduledEnd: String = "17:00",
    val startTime: Long = System.currentTimeMillis(),
    val endTime: Long? = null,
    @ColumnInfo(defaultValue = "0")
    val isTest: Boolean = false,
    val deletedAt: Long? = null
)

@Entity(
    tableName = "events",
    indices = [Index("shiftId")],
    foreignKeys = [
        ForeignKey(
            entity = ShiftEntity::class,
            parentColumns = ["id"],
            childColumns = ["shiftId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class EventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val shiftId: Long,
    val timestamp: Long = System.currentTimeMillis(),
    val type: String,
    val note: String = "",
    val source: String = "RECORDED",
    val replacesEventId: Long? = null
)

@Entity(
    tableName = "production",
    indices = [Index("shiftId")]
)
data class ProductionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val shiftId: Long,
    val timestamp: Long = System.currentTimeMillis(),
    val widthMm: Double,
    val heightMm: Double,
    val thicknessMm: Double,
    val quantity: Int,
    val workers: Int = 2,
    val handling: String = "MANUAL",
    val note: String = "",
    val reportId: Long? = null,
    val areaOverride: Double? = null
) {
    val area: Double
        get() = areaOverride ?: (widthMm * heightMm / 1000000.0 * quantity)

    val mass: Double
        get() = area * thicknessMm * 2.5
}

@Entity(
    tableName = "physical_condition",
    indices = [Index("shiftId")]
)
data class PhysicalConditionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val shiftId: Long,
    val timestamp: Long = System.currentTimeMillis(),
    val fatigue: Int = 0,
    val lowerBack: Int = 0,
    val upperBack: Int = 0,
    val shoulders: Int = 0,
    val hands: Int = 0,
    val legs: Int = 0,
    val feet: Int = 0,
    val note: String = ""
)

@Entity(
    tableName = "ai_analysis",
    indices = [Index("shiftId")]
)
data class AiAnalysisEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val shiftId: Long,
    val timestamp: Long = System.currentTimeMillis(),
    val provider: String = "ChatGPT",
    val model: String = "",
    val analysis: String,
    val correctionsJson: String = "[]",
    val approved: Boolean = false
)

@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey
    val id: Int = 1,
    val company: String = "",
    val employeeId: String = "",
    val department: String = "",
    val workZone: String = "",
    val shiftName: String = "Default",
    val scheduledStart: String = "09:00",
    val scheduledEnd: String = "17:00",
    val breakMinutes: Int = 30,
    val timeZone: String = java.time.ZoneId.systemDefault().id,
    val aiLanguage: String = "Russian",
    val anonymiseAiData: Boolean = true
)

@Entity(tableName = "production_reports", indices = [Index("shiftId")])
data class ProductionReportEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val shiftId: Long, val photo: String, val raw: String = "", val rows: String = "[]", val confirmed: Boolean = false)

@Dao
interface ShiftDao {
    @Query("SELECT * FROM shifts WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC")
    fun observeTrash(): Flow<List<ShiftEntity>>
    @Query("UPDATE shifts SET deletedAt = :time WHERE id = :id AND endTime IS NOT NULL AND deletedAt IS NULL")
    suspend fun trashShift(id: Long, time: Long): Int
    @Query("UPDATE shifts SET deletedAt = NULL WHERE id = :id")
    suspend fun restoreShift(id: Long)
    @Query("DELETE FROM shifts WHERE id = :id AND deletedAt IS NOT NULL AND endTime IS NOT NULL")
    suspend fun purgeShift(id: Long): Int
    @Query("DELETE FROM production WHERE shiftId = :id")
    suspend fun purgeProduction(id: Long)
    @Query("DELETE FROM production_reports WHERE shiftId = :id")
    suspend fun purgeReports(id: Long)
    @Query("DELETE FROM physical_condition WHERE shiftId = :id")
    suspend fun purgeCondition(id: Long)
    @Query("DELETE FROM ai_analysis WHERE shiftId = :id")
    suspend fun purgeAnalysis(id: Long)

    @Query("SELECT * FROM production_reports WHERE shiftId = :shiftId ORDER BY id DESC")
    fun observeReports(shiftId: Long): Flow<List<ProductionReportEntity>>
    @Query("DELETE FROM production_reports WHERE id = :id")
    suspend fun deleteReport(id: Long)
    @Insert suspend fun insertReport(report: ProductionReportEntity): Long
    @Update suspend fun updateReport(report: ProductionReportEntity)
    @Query("DELETE FROM production WHERE reportId = :id")
    suspend fun clearReportProduction(id: Long)


    @Query("UPDATE shifts SET isTest = :isTest WHERE id = :id")
    suspend fun setTestStatus(id: Long, isTest: Boolean)

    @Query("SELECT * FROM shifts WHERE isTest = 0 AND deletedAt IS NULL ORDER BY startTime DESC")
    fun observeWorkShifts(): Flow<List<ShiftEntity>>


    @Insert
    suspend fun insertShift(shift: ShiftEntity): Long

    @Update
    suspend fun updateShift(shift: ShiftEntity)

    @Query("SELECT * FROM shifts WHERE deletedAt IS NULL ORDER BY startTime DESC")
    fun observeShifts(): Flow<List<ShiftEntity>>

    @Query("""
        SELECT * FROM shifts
        WHERE endTime IS NULL
        ORDER BY startTime DESC LIMIT 1
    """)
    fun observeActiveShift(): Flow<ShiftEntity?>

    @Query("""
        SELECT * FROM shifts
        WHERE endTime IS NULL
        ORDER BY startTime DESC LIMIT 1
    """)
    suspend fun getActiveShift(): ShiftEntity?

    @Query("SELECT * FROM shifts WHERE id = :id LIMIT 1")
    suspend fun getShift(id: Long): ShiftEntity?

    @Insert
    suspend fun insertEvent(event: EventEntity): Long

    @Query("""
        SELECT * FROM events
        WHERE shiftId = :shiftId
        ORDER BY timestamp ASC, id ASC
    """)
    fun observeEvents(shiftId: Long): Flow<List<EventEntity>>

    @Query("""
        SELECT * FROM events
        WHERE shiftId = :shiftId
        ORDER BY timestamp ASC, id ASC
    """)
    suspend fun getEvents(shiftId: Long): List<EventEntity>

    @Query("SELECT * FROM production WHERE shiftId = :shiftId ORDER BY timestamp, id")
    fun observeAllProduction(shiftId: Long): Flow<List<ProductionEntity>>

    @Update
    suspend fun updateProduction(item: ProductionEntity)

    @Query("DELETE FROM production WHERE id = :id AND reportId IS NULL")
    suspend fun deleteManualProduction(id: Long)

    @Query("SELECT * FROM production WHERE shiftId = :shiftId AND reportId IS NOT NULL AND reportId != :reportId")
    suspend fun otherReportRows(shiftId: Long, reportId: Long): List<ProductionEntity>

    @Insert
    suspend fun insertProduction(item: ProductionEntity): Long

    @Query("""
        SELECT * FROM production
        WHERE shiftId = :shiftId AND (reportId IS NOT NULL OR note = '[additional production]' OR NOT EXISTS (SELECT 1 FROM production_reports WHERE shiftId = :shiftId AND confirmed = 1))
        ORDER BY timestamp ASC
    """)
    fun observeProduction(
        shiftId: Long
    ): Flow<List<ProductionEntity>>

    @androidx.room.Update
    suspend fun updateBodyCondition(item: PhysicalConditionEntity)

    @androidx.room.Delete
    suspend fun deleteBodyCondition(item: PhysicalConditionEntity)

    @Insert
    suspend fun insertCondition(
        item: PhysicalConditionEntity
    ): Long

    @Query("""
        SELECT * FROM physical_condition
        WHERE shiftId = :shiftId
        ORDER BY timestamp DESC
    """)
    fun observeCondition(
        shiftId: Long
    ): Flow<List<PhysicalConditionEntity>>

    @Insert
    suspend fun insertAnalysis(
        item: AiAnalysisEntity
    ): Long

    @Query("""
        SELECT * FROM ai_analysis
        WHERE shiftId = :shiftId
        ORDER BY timestamp DESC
    """)
    fun observeAnalysis(
        shiftId: Long
    ): Flow<List<AiAnalysisEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSettings(settings: SettingsEntity)

    @Query("SELECT * FROM settings WHERE id = 1")
    fun observeSettings(): Flow<SettingsEntity?>

    @Query("SELECT * FROM settings WHERE id = 1")
    suspend fun getSettings(): SettingsEntity?
}

@Database(
    entities = [
        ShiftEntity::class,
        EventEntity::class,
        ProductionEntity::class,
        PhysicalConditionEntity::class,
        AiAnalysisEntity::class,
        SettingsEntity::class, ProductionReportEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class ShiftDatabase : RoomDatabase() {

    abstract fun dao(): ShiftDao

    companion object {

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE shifts ADD COLUMN isTest INTEGER NOT NULL DEFAULT 0"
                )
            }
        }


        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE production ADD COLUMN reportId INTEGER")
                db.execSQL("ALTER TABLE production ADD COLUMN areaOverride REAL")
                db.execSQL("CREATE TABLE IF NOT EXISTS production_reports (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, shiftId INTEGER NOT NULL, photo TEXT NOT NULL, raw TEXT NOT NULL, rows TEXT NOT NULL, confirmed INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_production_reports_shiftId ON production_reports (shiftId)")
            }
        }
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE shifts ADD COLUMN deletedAt INTEGER")
            }
        }
        @Volatile
        private var INSTANCE: ShiftDatabase? = null

        fun get(context: Context): ShiftDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ShiftDatabase::class.java,
                    "shifttrack.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build().also {
                    INSTANCE = it
                }
            }
        }
    }
}
