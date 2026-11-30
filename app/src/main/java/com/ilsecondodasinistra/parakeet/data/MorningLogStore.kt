package com.ilsecondodasinistra.parakeet.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.ilsecondodasinistra.parakeet.domain.LogTask
import com.ilsecondodasinistra.parakeet.domain.MorningLog
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** One morning (5.9). [details] is the list of [LogTask] as JSON. [summaryNotified] stays on this device. */
@Entity(tableName = "morning_logs")
data class MorningLogEntity(
    @PrimaryKey val epochDay: Long,
    val wakeAtMillis: Long,
    val stopAtMillis: Long?,
    @ColumnInfo(defaultValue = "0") val snoozes: Int,
    val routineUid: String?,
    val routineName: String?,
    val exitAtMillis: Long?,
    @ColumnInfo(defaultValue = "0") val outcome: Int,
    @ColumnInfo(defaultValue = "0") val lateMillis: Long,
    val finishedAtMillis: Long?,
    @ColumnInfo(defaultValue = "''") val details: String,
    @ColumnInfo(defaultValue = "0") val summaryNotified: Boolean,
    @ColumnInfo(defaultValue = "0") val updatedAt: Long,
)

@Dao
interface MorningLogDao {
    @Query("SELECT * FROM morning_logs ORDER BY epochDay")
    fun observeAll(): Flow<List<MorningLogEntity>>

    @Query("SELECT * FROM morning_logs ORDER BY epochDay")
    suspend fun all(): List<MorningLogEntity>

    @Query("SELECT * FROM morning_logs WHERE epochDay = :epochDay")
    suspend fun byDay(epochDay: Long): MorningLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: MorningLogEntity)

    @Query("DELETE FROM morning_logs WHERE updatedAt <= :clearedAt")
    suspend fun deleteUpTo(clearedAt: Long)

    @Query("DELETE FROM morning_logs")
    suspend fun deleteAll()
}

/** 5.8 → 5.9: one row per morning, for the statistics. */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `morning_logs` (`epochDay` INTEGER NOT NULL, `wakeAtMillis` INTEGER NOT NULL, " +
                "`stopAtMillis` INTEGER, `snoozes` INTEGER NOT NULL DEFAULT 0, `routineUid` TEXT, `routineName` TEXT, " +
                "`exitAtMillis` INTEGER, `outcome` INTEGER NOT NULL DEFAULT 0, `lateMillis` INTEGER NOT NULL DEFAULT 0, " +
                "`finishedAtMillis` INTEGER, `details` TEXT NOT NULL DEFAULT '', `summaryNotified` INTEGER NOT NULL DEFAULT 0, " +
                "`updatedAt` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`epochDay`))",
        )
    }
}

private val detailsJson = Json { ignoreUnknownKeys = true }
private val detailsSerializer = ListSerializer(LogTask.serializer())

fun encodeLogTasks(tasks: List<LogTask>): String = detailsJson.encodeToString(detailsSerializer, tasks)

fun decodeLogTasks(raw: String): List<LogTask> =
    if (raw.isBlank()) emptyList() else runCatching { detailsJson.decodeFromString(detailsSerializer, raw) }.getOrDefault(emptyList())

fun MorningLogEntity.toDomain() = MorningLog(
    epochDay, wakeAtMillis, stopAtMillis, snoozes, routineUid, routineName, exitAtMillis, outcome, lateMillis,
    finishedAtMillis, decodeLogTasks(details), updatedAt,
)

fun MorningLog.toEntity(summaryNotified: Boolean, updatedAt: Long) = MorningLogEntity(
    epochDay, wakeAtMillis, stopAtMillis, snoozes, routineUid, routineName, exitAtMillis, outcome, lateMillis,
    finishedAtMillis, encodeLogTasks(tasks), summaryNotified, updatedAt,
)
