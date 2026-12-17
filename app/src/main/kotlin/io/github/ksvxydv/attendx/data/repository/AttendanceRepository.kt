package io.github.ksvxydv.attendx.data.repository

import androidx.room.withTransaction
import io.github.ksvxydv.attendx.data.local.AttendXDatabase
import io.github.ksvxydv.attendx.data.local.dao.AttendanceRecordDao
import io.github.ksvxydv.attendx.data.local.dao.HolidayDao
import io.github.ksvxydv.attendx.data.local.dao.SemesterDao
import io.github.ksvxydv.attendx.data.local.dao.SubjectDao
import io.github.ksvxydv.attendx.data.local.dao.TimetableSlotDao
import io.github.ksvxydv.attendx.data.mapper.toDomain
import io.github.ksvxydv.attendx.data.mapper.toEntity
import io.github.ksvxydv.attendx.domain.TimetableExpander
import io.github.ksvxydv.attendx.domain.model.AttendanceRecord
import io.github.ksvxydv.attendx.domain.model.AttendanceStatus
import io.github.ksvxydv.attendx.domain.model.ComponentType
import io.github.ksvxydv.attendx.domain.model.Holiday
import io.github.ksvxydv.attendx.domain.model.Semester
import io.github.ksvxydv.attendx.domain.model.Subject
import io.github.ksvxydv.attendx.domain.model.SubjectBaseline
import io.github.ksvxydv.attendx.domain.model.TimetableSlot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single write-path repository for AttendX persistence.
 *
 * Every attendance mutation flows through [mark], [unmark], [unmarkById], or [markDayCancelled],
 * ensuring idempotency on `(slotId, dateEpochDay)`, keeping `UNMARKED` out of the database, and
 * centrally triggering widget and alarm synchronization.
 */
@Singleton
class AttendanceRepository @Inject constructor(
    private val database: AttendXDatabase,
    private val semesterDao: SemesterDao,
    private val subjectDao: SubjectDao,
    private val timetableSlotDao: TimetableSlotDao,
    private val attendanceRecordDao: AttendanceRecordDao,
    private val holidayDao: HolidayDao,
    private val widgetSyncTrigger: WidgetSyncTrigger,
    private val alarmSyncTrigger: AlarmSyncTrigger,
    private val clock: EpochClock,
) {

    // -------------------------------------------------------------------------
    // Observations
    // -------------------------------------------------------------------------

    fun observeSemesters(): Flow<List<Semester>> =
        semesterDao.observeAll().map { entities -> entities.map { it.toDomain() } }

    fun observeActiveSemester(): Flow<Semester?> =
        semesterDao.observeActive().map { it?.toDomain() }

    fun observeSubjects(semesterId: String): Flow<List<Subject>> =
        subjectDao.observeBySemester(semesterId).map { entities -> entities.map { it.toDomain() } }

    fun observeBaselines(semesterId: String): Flow<List<SubjectBaseline>> =
        subjectDao.observeBaselinesBySemester(semesterId).map { entities ->
            entities.map { it.toDomain() }
        }

    fun observeActiveSlots(semesterId: String): Flow<List<TimetableSlot>> =
        timetableSlotDao.observeActiveBySemester(semesterId).map { entities ->
            entities.map { it.toDomain() }
        }

    fun observeRecordsBySemester(semesterId: String): Flow<List<AttendanceRecord>> =
        attendanceRecordDao.observeBySemester(semesterId).map { entities ->
            entities.map { it.toDomain() }
        }

    fun observeRecordsBySubject(subjectId: String): Flow<List<AttendanceRecord>> =
        attendanceRecordDao.observeBySubject(subjectId).map { entities ->
            entities.map { it.toDomain() }
        }

    fun observeRecordsByDate(dateEpochDay: Long): Flow<List<AttendanceRecord>> =
        attendanceRecordDao.observeByDate(dateEpochDay).map { entities ->
            entities.map { it.toDomain() }
        }

    fun observeHolidays(semesterId: String): Flow<List<Holiday>> =
        holidayDao.observeBySemester(semesterId).map { entities -> entities.map { it.toDomain() } }

    // -------------------------------------------------------------------------
    // One-Shot Snapshots (used by Alarms, Notifications, and Glance Widget)
    // -------------------------------------------------------------------------

    suspend fun getActiveSemester(): Semester? = semesterDao.getActive()?.toDomain()

    suspend fun getSubjects(semesterId: String): List<Subject> =
        subjectDao.getAllBySemester(semesterId).map { it.toDomain() }

    suspend fun getSubjectById(subjectId: String): Subject? =
        subjectDao.getById(subjectId)?.toDomain()

    suspend fun getBaselines(semesterId: String): List<SubjectBaseline> =
        subjectDao.getBaselinesBySemester(semesterId).map { it.toDomain() }

    suspend fun getActiveSlots(semesterId: String): List<TimetableSlot> =
        timetableSlotDao.getActiveBySemester(semesterId).map { it.toDomain() }

    suspend fun getSlotById(slotId: String): TimetableSlot? =
        timetableSlotDao.getById(slotId)?.toDomain()

    suspend fun getRecordsBySemester(semesterId: String): List<AttendanceRecord> =
        attendanceRecordDao.getBySemester(semesterId).map { it.toDomain() }

    suspend fun getRecordsByDate(dateEpochDay: Long): List<AttendanceRecord> =
        attendanceRecordDao.getByDate(dateEpochDay).map { it.toDomain() }

    suspend fun getRecordBySlotAndDate(slotId: String, dateEpochDay: Long): AttendanceRecord? =
        attendanceRecordDao.getBySlotAndDate(slotId, dateEpochDay)?.toDomain()

    suspend fun getHolidays(semesterId: String): List<Holiday> =
        holidayDao.getBySemester(semesterId).map { it.toDomain() }

    // -------------------------------------------------------------------------
    // Single Write Path — Attendance Mutations
    // -------------------------------------------------------------------------

    /**
     * Records or updates attendance for a scheduled slot or extra class.
     *
     * When [slotId] is non-null, writes are idempotent on `(slotId, dateEpochDay)`: an existing
     * row preserves its UUID `id` and updates status, units snapshot, note, and `updatedAt`.
     */
    suspend fun mark(
        subjectId: String,
        componentType: ComponentType,
        slotId: String?,
        dateEpochDay: Long,
        status: AttendanceStatus,
        unitsSnapshot: Int,
        note: String? = null,
        recordId: String? = null,
    ): AttendanceRecord {
        require(unitsSnapshot >= 1) { "unitsSnapshot must be >= 1, got $unitsSnapshot" }

        val now = clock.nowMillis()
        val persisted = database.withTransaction {
            val existing = if (slotId != null) {
                attendanceRecordDao.getBySlotAndDate(slotId, dateEpochDay)
            } else if (recordId != null) {
                attendanceRecordDao.getById(recordId)
            } else {
                null
            }

            val record = AttendanceRecord(
                id = existing?.id ?: recordId ?: UUID.randomUUID().toString(),
                subjectId = subjectId,
                componentType = componentType,
                slotId = slotId,
                dateEpochDay = dateEpochDay,
                status = status,
                unitsSnapshot = unitsSnapshot,
                note = note,
                updatedAt = now,
            )
            attendanceRecordDao.upsert(record.toEntity())
            record
        }

        notifySideEffects()
        return persisted
    }

    /**
     * Removes a recorded status for `(slotId, dateEpochDay)` instead of storing `UNMARKED`.
     * Returns true if a row was deleted.
     */
    suspend fun unmark(slotId: String, dateEpochDay: Long): Boolean {
        val deleted = attendanceRecordDao.deleteBySlotAndDate(slotId, dateEpochDay) > 0
        if (deleted) {
            notifySideEffects()
        }
        return deleted
    }

    /**
     * Removes a recorded status by [recordId] (for example, an extra class with `slotId == null`).
     * Returns true if a row was deleted.
     */
    suspend fun unmarkById(recordId: String): Boolean {
        val deleted = attendanceRecordDao.deleteById(recordId) > 0
        if (deleted) {
            notifySideEffects()
        }
        return deleted
    }

    /**
     * Marks all scheduled classes in [semesterId] on [dateEpochDay] as [AttendanceStatus.CANCELLED].
     * Returns the number of slot records created or updated.
     */
    suspend fun markDayCancelled(semesterId: String, dateEpochDay: Long): Int {
        val now = clock.nowMillis()
        val updatedCount = database.withTransaction {
            val slots = timetableSlotDao.getActiveBySemester(semesterId).map { it.toDomain() }
            val holidays = holidayDao.getBySemester(semesterId).map { it.toDomain() }
            val occurrences = TimetableExpander.expand(
                slots = slots,
                holidays = holidays,
                fromEpochDay = dateEpochDay,
                toEpochDay = dateEpochDay,
            )

            for (occurrence in occurrences) {
                val existing = attendanceRecordDao.getBySlotAndDate(occurrence.slot.id, dateEpochDay)
                val cancelled = AttendanceRecord(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    subjectId = occurrence.slot.subjectId,
                    componentType = occurrence.slot.componentType,
                    slotId = occurrence.slot.id,
                    dateEpochDay = dateEpochDay,
                    status = AttendanceStatus.CANCELLED,
                    unitsSnapshot = occurrence.slot.units,
                    note = existing?.note,
                    updatedAt = now,
                )
                attendanceRecordDao.upsert(cancelled.toEntity())
            }
            occurrences.size
        }

        if (updatedCount > 0) {
            notifySideEffects()
        }
        return updatedCount
    }

    // -------------------------------------------------------------------------
    // Semesters, Subjects, Baselines, Timetable Slots, Holidays
    // -------------------------------------------------------------------------

    suspend fun upsertSemester(semester: Semester) {
        val stamped = semester.copy(updatedAt = clock.nowMillis())
        database.withTransaction {
            if (stamped.isActive) {
                semesterDao.clearActive(stamped.updatedAt)
            }
            semesterDao.upsert(stamped.toEntity())
        }
        notifySideEffects()
    }

    suspend fun setActiveSemester(semesterId: String) {
        val now = clock.nowMillis()
        database.withTransaction {
            semesterDao.clearActive(now)
            semesterDao.markActive(semesterId, now)
        }
        notifySideEffects()
    }

    suspend fun upsertSubject(subject: Subject) {
        subjectDao.upsert(subject.copy(updatedAt = clock.nowMillis()).toEntity())
        notifySideEffects()
    }

    suspend fun setSubjectArchived(subjectId: String, isArchived: Boolean) {
        subjectDao.setArchived(subjectId, isArchived, clock.nowMillis())
        notifySideEffects()
    }

    suspend fun upsertBaseline(baseline: SubjectBaseline) {
        subjectDao.upsertBaseline(baseline.copy(updatedAt = clock.nowMillis()).toEntity())
        widgetSyncTrigger.onAttendanceMutated()
    }

    suspend fun upsertSlot(slot: TimetableSlot) {
        timetableSlotDao.upsert(slot.copy(updatedAt = clock.nowMillis()).toEntity())
        notifySideEffects()
    }

    /**
     * Closes an active timetable slot on [effectiveToEpochDay] rather than deleting it, preserving
     * historical attendance records.
     */
    suspend fun closeSlot(slotId: String, effectiveToEpochDay: Long) {
        timetableSlotDao.closeSlot(slotId, effectiveToEpochDay, clock.nowMillis())
        notifySideEffects()
    }

    /**
     * Removes a newly created slot (`effectiveFromEpochDay >= todayEpochDay` with no recorded
     * attendance) directly, or closes an existing/recorded slot strictly before [todayEpochDay]
     * (or before its `effectiveFromEpochDay` if future-dated) so past records stay intact.
     */
    suspend fun removeOrCloseSlot(slot: TimetableSlot, todayEpochDay: Long) {
        val now = clock.nowMillis()
        database.withTransaction {
            val recordCount = attendanceRecordDao.countBySlotId(slot.id)
            if (slot.effectiveFromEpochDay >= todayEpochDay && recordCount == 0) {
                timetableSlotDao.deleteById(slot.id)
            } else {
                val effectiveTo = if (slot.effectiveFromEpochDay <= todayEpochDay) {
                    todayEpochDay - 1L
                } else {
                    slot.effectiveFromEpochDay - 1L
                }
                timetableSlotDao.closeSlot(slot.id, effectiveTo, now)
            }
        }
        notifySideEffects()
    }

    /**
     * Replaces an existing slot by closing [oldSlotId] at `newSlot.effectiveFromEpochDay - 1` and
     * inserting [newSlot] in a single transaction, preserving historical records.
     */
    suspend fun replaceSlot(oldSlotId: String, newSlot: TimetableSlot) {
        val now = clock.nowMillis()
        database.withTransaction {
            timetableSlotDao.closeSlot(
                slotId = oldSlotId,
                effectiveToEpochDay = newSlot.effectiveFromEpochDay - 1L,
                updatedAt = now,
            )
            timetableSlotDao.upsert(newSlot.copy(updatedAt = now).toEntity())
        }
        notifySideEffects()
    }

    suspend fun upsertHoliday(holiday: Holiday) {
        holidayDao.upsert(holiday.copy(updatedAt = clock.nowMillis()).toEntity())
        notifySideEffects()
    }

    suspend fun deleteHoliday(holidayId: String) {
        if (holidayDao.deleteById(holidayId) > 0) {
            notifySideEffects()
        }
    }

    private suspend fun notifySideEffects() {
        widgetSyncTrigger.onAttendanceMutated()
        alarmSyncTrigger.rescheduleNextAlarm()
    }
}
