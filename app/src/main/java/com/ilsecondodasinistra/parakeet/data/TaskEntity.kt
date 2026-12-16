package com.ilsecondodasinistra.parakeet.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import com.ilsecondodasinistra.parakeet.domain.Task
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val minutes: Int,
    val checked: Boolean,
    val position: Int,
    @ColumnInfo(defaultValue = "0") val buffer: Boolean = false,
    /** Identity across devices (the sync); [id] stays local. */
    @ColumnInfo(defaultValue = "''") val uid: String = "",
    /** Last edit (ms). 0 = never touched since it was seeded: it does not travel (see docs/sync.md). */
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0,
    /** The head of a group of activities of a routine (see [Task.group]). */
    @ColumnInfo(defaultValue = "0") val group: Boolean = false,
)

fun TaskEntity.toDomain() = Task(id, name, minutes, checked, position, buffer, group)
fun Task.toEntity(uid: String = newUid(), updatedAt: Long = 0) = TaskEntity(id, name, minutes, checked, position, buffer, uid, updatedAt, group)

/** Just the identity of a catalog activity. */
data class TaskUid(val id: Long, val uid: String)

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY position, id")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE uid = :uid AND uid != ''")
    suspend fun byUid(uid: String): TaskEntity?

    @Query("SELECT id, uid FROM tasks WHERE id IN (:ids)")
    suspend fun uidsByIds(ids: List<Long>): List<TaskUid>

    /** Heads of groups that no routine uses, made before [before] (a head just made may still be waiting for its routine to be saved). */
    @Query("SELECT id FROM tasks WHERE `group` = 1 AND updatedAt < :before AND id NOT IN (SELECT taskId FROM routine_tasks)")
    suspend fun unusedGroupIds(before: Long): List<Long>

    @Query("SELECT COUNT(*) FROM tasks")
    suspend fun count(): Int

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun byId(id: Long): TaskEntity?

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM tasks")
    suspend fun nextPosition(): Int

    @Insert
    suspend fun insert(task: TaskEntity): Long

    @Insert
    suspend fun insertAll(tasks: List<TaskEntity>)

    @Update
    suspend fun update(task: TaskEntity)

    @Query("UPDATE tasks SET checked = :checked WHERE id = :id")
    suspend fun setChecked(id: Long, checked: Boolean)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(
    entities = [TaskEntity::class, RoutineEntity::class, RoutineTaskEntity::class, DayPlanEntity::class, TombstoneEntity::class, MorningLogEntity::class],
    version = 8,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun planDao(): PlanDao
    abstract fun syncDao(): SyncDao
    abstract fun morningLogDao(): MorningLogDao
}
