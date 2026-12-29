package com.ilsecondodasinistra.parakeet.data

import com.ilsecondodasinistra.parakeet.alarm.PostWake
import com.ilsecondodasinistra.parakeet.domain.EditStamp
import com.ilsecondodasinistra.parakeet.domain.LogOutcome
import com.ilsecondodasinistra.parakeet.domain.MorningLog
import com.ilsecondodasinistra.parakeet.domain.MorningLogBuilder
import com.ilsecondodasinistra.parakeet.domain.MorningRectify
import com.ilsecondodasinistra.parakeet.domain.PostWakeTimeline
import com.ilsecondodasinistra.parakeet.domain.Task
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Writes the history of the mornings: one row at Stop (alarm side), completed when the plan is closed or the exit comes
 * (post-wake side). Test alarms and the rehearsal never write.
 */
@Singleton
class MorningLogger @Inject constructor(
    private val dao: MorningLogDao,
    private val taskDao: TaskDao,
    private val planDao: PlanDao,
    private val settings: SettingsRepository,
    private val clock: Clock,
    // Lazy: the post-wake side uses this logger too
    private val postWake: dagger.Lazy<PostWake>,
) {
    private val mutex = Mutex()

    val logs = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    /** The time of an edit that replaces [old], and always after the history was last cleared. */
    private suspend fun stamp(old: MorningLogEntity?): Long =
        EditStamp.next(clock.millis(), old?.updatedAt, settings.morningLogsClearedAt())

    /** The user stopped the alarm of [epochDay]: the wake-up that was planned, when it really stopped, how many snoozes. */
    suspend fun recordStop(epochDay: Long, wakeAtMillis: Long, stopAtMillis: Long, snoozes: Int, routineId: Long?, routineName: String?) =
        mutex.withLock {
            val routineUid = routineId?.let { planDao.routineById(it)?.uid?.takeIf(String::isNotEmpty) }
            val log = MorningLog(epochDay, wakeAtMillis, stopAtMillis, snoozes, routineUid, routineName)
            dao.put(log.toEntity(summaryNotified = false, updatedAt = stamp(dao.byDay(epochDay))))
        }

    /**
     * Completes the row of the session's day if the morning is over (plan closed or exit reached). Returns true when
     * the row was written. A morning already closed with every activity resolved is final.
     */
    suspend fun close(session: PostWakeSession, catalog: List<Task>, nowMillis: Long): Boolean = mutex.withLock {
        if (session.msPerMinute != PostWakeTimeline.MINUTE_MILLIS) return@withLock false // the rehearsal
        // Closed long after the exit (the phone was off): the delay is what it was AT the exit, not what the clock says now
        val state = MorningLogBuilder.settle(nowMillis, session.exitAtMillis) { PostWake.timeline(session, catalog, it) }
        val existing = dao.byDay(session.day)
        if (existing != null && existing.finishedAtMillis != null) return@withLock false
        val base = existing?.toDomain() ?: MorningLog(
            session.day, session.wakeAtMillis, session.startedAtMillis, 0, null, null,
        )
        val uids = taskDao.uidsByIds(catalog.map { it.id }).associate { it.id to it.uid }
        val closed = MorningLogBuilder.close(base, state) { uids[it]?.takeIf(String::isNotEmpty) } ?: return@withLock false
        if (existing != null && existing.toDomain().copy(updatedAt = 0) == closed.copy(updatedAt = 0)) return@withLock false
        dao.put(closed.toEntity(existing?.summaryNotified ?: false, stamp(existing)))
        true
    }

    /**
     * A morning closed with everything resolved is open again (a skipped activity was brought back): the row goes back to
     * what it was while the morning ran, so the next closing writes it anew. Not for the rehearsal.
     */
    suspend fun reopen(session: PostWakeSession): Boolean = mutex.withLock {
        if (session.msPerMinute != PostWakeTimeline.MINUTE_MILLIS) return@withLock false
        val row = dao.byDay(session.day) ?: return@withLock false
        if (row.finishedAtMillis == null) return@withLock false
        dao.put(row.copy(
            exitAtMillis = null, outcome = LogOutcome.NONE, lateMillis = 0, finishedAtMillis = null, details = "",
            summaryNotified = false, updatedAt = stamp(row),
        ))
        true
    }

    /**
     * The user puts the morning of [epochDay] right: see [MorningRectify.apply]. False when there is nothing to put right
     * (no such morning, not followed, too old, or already as said).
     */
    suspend fun rectify(epochDay: Long, leftAtMillis: Long?, doneUids: Set<String>?, todayEpochDay: Long): Boolean = mutex.withLock {
        val row = dao.byDay(epochDay) ?: return@withLock false
        val log = row.toDomain()
        if (!MorningRectify.canRectify(log, todayEpochDay)) return@withLock false
        val fixed = MorningRectify.apply(log, leftAtMillis, doneUids)
        if (fixed.copy(updatedAt = 0) == log.copy(updatedAt = 0)) return@withLock false
        dao.put(fixed.toEntity(row.summaryNotified, stamp(row)))
        // A "how it went" notification still on screen told the morning as it was before it was put right
        postWake.get().refreshSummary(epochDay)
        true
    }

    /** The log of [epochDay] if it was closed and its summary has not been shown yet; marks it as shown. */
    suspend fun takeSummary(epochDay: Long): MorningLog? = mutex.withLock {
        val row = dao.byDay(epochDay) ?: return@withLock null
        if (row.outcome == LogOutcome.NONE || row.summaryNotified) return@withLock null
        dao.put(row.copy(summaryNotified = true))
        row.toDomain()
    }

    /** Debug builds only: fills the history with made-up mornings. */
    suspend fun putAll(logs: List<MorningLog>) = mutex.withLock {
        logs.forEach { dao.put(it.toEntity(summaryNotified = true, updatedAt = clock.millis())) }
    }

    suspend fun clearAll() = mutex.withLock {
        // After every row it clears, or the ones from a phone whose clock runs ahead would come back
        val cleared = EditStamp.next(clock.millis(), settings.morningLogsClearedAt(), dao.all().maxOfOrNull { it.updatedAt })
        dao.deleteAll()
        settings.setMorningLogsClearedAt(cleared)
    }

    suspend fun current(): List<MorningLog> = dao.all().map { it.toDomain() }
}
