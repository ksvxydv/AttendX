package io.github.ksvxydv.bunkmath.data.repository

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.local.dao.AttendanceRecordDao
import io.github.ksvxydv.bunkmath.data.local.dao.HolidayDao
import io.github.ksvxydv.bunkmath.data.local.dao.SemesterDao
import io.github.ksvxydv.bunkmath.data.local.dao.SubjectDao
import io.github.ksvxydv.bunkmath.data.local.dao.TimetableSlotDao
import io.github.ksvxydv.bunkmath.data.mapper.toDomain
import io.github.ksvxydv.bunkmath.data.mapper.toEntity
import io.github.ksvxydv.bunkmath.domain.TimetableExpander
import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSlotDraft
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSubjectDraft
import io.github.ksvxydv.bunkmath.domain.scan.SlotKey
import io.github.ksvxydv.bunkmath.domain.scan.SubjectMatchStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Typed outcome for inline notification attendance actions. */
sealed interface NotificationMarkResult {
    data class Marked(val record: AttendanceRecord) : NotificationMarkResult
    data class AlreadyMarked(val record: AttendanceRecord) : NotificationMarkResult
    data class StaleTarget(val reason: String) : NotificationMarkResult
}

/** Prior slot status snapshot captured by [AttendanceRepository.markDayCancelledWithSnapshot] for atomic Undo. */
data class CancelledDaySnapshot(
    val dateEpochDay: Long,
    val affectedSlotIds: List<String>,
    val previousRecords: List<AttendanceRecord>,
) {
    val updatedCount: Int get() = affectedSlotIds.size
}

/**
 * Single write-path repository for BunkMath persistence.
 *
 * Every attendance mutation flows through [mark], [unmark], [unmarkById], or [markDayCancelled],
 * ensuring idempotency on `(slotId, dateEpochDay)`, keeping `UNMARKED` out of the database, and
 * centrally triggering widget and alarm synchronization.
 */
@Singleton
class AttendanceRepository @Inject constructor(
    private val database: BunkMathDatabase,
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
     * Validates a notification action target and routes writes through [mark].
     * Returns [NotificationMarkResult.StaleTarget] if the slot/subject no longer exists.
     */
    suspend fun markFromNotification(
        subjectId: String,
        componentType: ComponentType,
        slotId: String,
        dateEpochDay: Long,
        status: AttendanceStatus,
        unitsSnapshot: Int,
    ): NotificationMarkResult {
        if (unitsSnapshot < 1) {
            return NotificationMarkResult.StaleTarget("Invalid unitsSnapshot: $unitsSnapshot")
        }
        return try {
            val subject = subjectDao.getById(subjectId)
                ?: return NotificationMarkResult.StaleTarget("Subject $subjectId no longer exists")
            val slot = timetableSlotDao.getById(slotId)
                ?: return NotificationMarkResult.StaleTarget("Timetable slot $slotId no longer exists")
            if (slot.subjectId != subject.id) {
                return NotificationMarkResult.StaleTarget(
                    "Timetable slot $slotId does not belong to subject $subjectId",
                )
            }
            val existing = attendanceRecordDao.getBySlotAndDate(slotId, dateEpochDay)
            if (
                existing != null &&
                existing.subjectId == subjectId &&
                existing.status == status &&
                existing.unitsSnapshot == unitsSnapshot
            ) {
                return NotificationMarkResult.AlreadyMarked(existing.toDomain())
            }
            val record = mark(
                subjectId = subjectId,
                componentType = componentType,
                slotId = slotId,
                dateEpochDay = dateEpochDay,
                status = status,
                unitsSnapshot = unitsSnapshot,
            )
            NotificationMarkResult.Marked(record)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SQLiteConstraintException) {
            NotificationMarkResult.StaleTarget(e.message ?: "Foreign key constraint failed")
        }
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
     * Marks scheduled classes in [semesterId] on [dateEpochDay] as [AttendanceStatus.CANCELLED].
     *
     * By default (`overwriteExisting = false`), only unmarked slots are cancelled so existing
     * Present/Absent/Excused marks are never silently overwritten.
     *
     * Returns the number of slot records created or updated.
     */
    suspend fun markDayCancelled(
        semesterId: String,
        dateEpochDay: Long,
        overwriteExisting: Boolean = false,
    ): Int = markDayCancelledWithSnapshot(
        semesterId = semesterId,
        dateEpochDay = dateEpochDay,
        overwriteExisting = overwriteExisting,
    ).updatedCount

    /**
     * Atomically cancels scheduled classes on [dateEpochDay] and returns a [CancelledDaySnapshot]
     * capturing the exact previous records so callers can offer an atomic Undo action.
     */
    suspend fun markDayCancelledWithSnapshot(
        semesterId: String,
        dateEpochDay: Long,
        overwriteExisting: Boolean = false,
    ): CancelledDaySnapshot = markDayStatusWithSnapshot(
        semesterId = semesterId,
        dateEpochDay = dateEpochDay,
        status = AttendanceStatus.CANCELLED,
        overwriteExisting = overwriteExisting,
    )

    /**
     * Atomically applies [status] to scheduled classes in [semesterId] on [dateEpochDay] and returns
     * a [CancelledDaySnapshot] capturing the exact previous records for atomic Undo.
     *
     * By default (`overwriteExisting = false`), already-marked slots are strictly preserved.
     */
    suspend fun markDayStatusWithSnapshot(
        semesterId: String,
        dateEpochDay: Long,
        status: AttendanceStatus,
        overwriteExisting: Boolean = false,
    ): CancelledDaySnapshot {
        val now = clock.nowMillis()
        val snapshot = database.withTransaction {
            val slots = timetableSlotDao.getActiveBySemester(semesterId).map { it.toDomain() }
            val holidays = holidayDao.getBySemester(semesterId).map { it.toDomain() }
            val occurrences = TimetableExpander.expand(
                slots = slots,
                holidays = holidays,
                fromEpochDay = dateEpochDay,
                toEpochDay = dateEpochDay,
            )

            val affectedSlotIds = mutableListOf<String>()
            val previousRecords = mutableListOf<AttendanceRecord>()

            for (occurrence in occurrences) {
                val existingEntity = attendanceRecordDao.getBySlotAndDate(occurrence.slot.id, dateEpochDay)
                if (existingEntity != null && !overwriteExisting) {
                    continue
                }
                affectedSlotIds.add(occurrence.slot.id)
                if (existingEntity != null) {
                    previousRecords.add(existingEntity.toDomain())
                }
                val updated = AttendanceRecord(
                    id = existingEntity?.id ?: UUID.randomUUID().toString(),
                    subjectId = occurrence.slot.subjectId,
                    componentType = occurrence.slot.componentType,
                    slotId = occurrence.slot.id,
                    dateEpochDay = dateEpochDay,
                    status = status,
                    unitsSnapshot = occurrence.slot.units,
                    note = existingEntity?.note,
                    updatedAt = now,
                )
                attendanceRecordDao.upsert(updated.toEntity())
            }
            CancelledDaySnapshot(
                dateEpochDay = dateEpochDay,
                affectedSlotIds = affectedSlotIds,
                previousRecords = previousRecords,
            )
        }

        if (snapshot.updatedCount > 0) {
            notifySideEffects()
        }
        return snapshot
    }

    /**
     * Atomically restores all slot statuses captured in [snapshot], deleting rows that were
     * previously unmarked and restoring previously marked rows to their exact prior values.
     */
    suspend fun restoreDaySnapshot(snapshot: CancelledDaySnapshot) {
        if (snapshot.affectedSlotIds.isEmpty()) return
        val previousBySlotId = snapshot.previousRecords
            .filter { it.slotId != null }
            .associateBy { it.slotId!! }

        database.withTransaction {
            for (slotId in snapshot.affectedSlotIds) {
                val prior = previousBySlotId[slotId]
                if (prior == null) {
                    attendanceRecordDao.deleteBySlotAndDate(slotId, snapshot.dateEpochDay)
                } else {
                    attendanceRecordDao.upsert(prior.toEntity())
                }
            }
        }
        notifySideEffects()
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

    /**
     * Atomically saves a [subject] and its mid-semester [baselines] inside a single Room
     * transaction, then fires widget and alarm side effects once on commit.
     */
    suspend fun saveSubjectWithBaselines(
        subject: Subject,
        baselines: List<SubjectBaseline>,
    ) {
        val now = clock.nowMillis()
        database.withTransaction {
            subjectDao.upsert(subject.copy(updatedAt = now).toEntity())
            if (baselines.isNotEmpty()) {
                subjectDao.upsertAllBaselines(
                    baselines.map { it.copy(updatedAt = now).toEntity() },
                )
            }
        }
        notifySideEffects()
    }

    suspend fun setSubjectArchived(subjectId: String, isArchived: Boolean) {
        subjectDao.setArchived(subjectId, isArchived, clock.nowMillis())
        notifySideEffects()
    }

    suspend fun upsertBaseline(baseline: SubjectBaseline) {
        subjectDao.upsertBaseline(baseline.copy(updatedAt = clock.nowMillis()).toEntity())
        notifySideEffects()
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
     *
     * Any recorded attendance on or after [todayEpochDay] remains visible and removable as an
     * orphaned extra-class entry on Today and Calendar.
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
     * Replaces an existing slot by inserting [newSlot], re-pointing any attendance records on or
     * after `newSlot.effectiveFromEpochDay` from [oldSlotId] to `newSlot.id`, and closing
     * [oldSlotId] at `newSlot.effectiveFromEpochDay - 1` inside a single transaction.
     */
    suspend fun replaceSlot(oldSlotId: String, newSlot: TimetableSlot) {
        val now = clock.nowMillis()
        database.withTransaction {
            timetableSlotDao.upsert(newSlot.copy(updatedAt = now).toEntity())
            if (oldSlotId != newSlot.id) {
                attendanceRecordDao.reassignSlotFromDate(
                    oldSlotId = oldSlotId,
                    newSlotId = newSlot.id,
                    fromEpochDay = newSlot.effectiveFromEpochDay,
                    updatedAt = now,
                )
                timetableSlotDao.closeSlot(
                    slotId = oldSlotId,
                    effectiveToEpochDay = newSlot.effectiveFromEpochDay - 1L,
                    updatedAt = now,
                )
            }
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

    /**
     * Atomically persists approved scanned subjects and weekly timetable slots inside a single
     * Room transaction with DB-level deduplication via canonical [SlotKey], then triggers Glance
     * widget and class-end alarm synchronization.
     */
    suspend fun importExtractedTimetable(
        semesterId: String,
        subjects: List<ImportedSubjectDraft>,
        slots: List<ImportedSlotDraft>,
        effectiveFromEpochDay: Long,
    ): TimetableImportResult {
        val now = clock.nowMillis()
        val result = database.withTransaction {
            val existingSubjects = subjectDao.getAllBySemester(semesterId)
                .filter { !it.isArchived }
                .map { it.toDomain() }
            val existingByCode = LinkedHashMap<String, Subject>()
            val existingByName = LinkedHashMap<String, Subject>()
            for (subject in existingSubjects) {
                val normCode = SlotKey.normalizeCode(subject.code)
                if (normCode.isNotEmpty()) existingByCode.putIfAbsent(normCode, subject)
                val normName = SlotKey.normalizeName(subject.name)
                if (normName.isNotEmpty()) existingByName.putIfAbsent(normName, subject)
            }

            val resolvedSubjectIds = HashMap<String, String>()
            val subjectsToInsert = ArrayList<Subject>()

            for (draft in subjects) {
                if (!draft.isIncluded) continue
                val trimmedName = draft.name.trim()
                if (trimmedName.isEmpty()) continue

                when (val status = draft.matchStatus) {
                    is SubjectMatchStatus.MatchedExisting -> {
                        resolvedSubjectIds[draft.draftId] = status.existingId
                    }
                    SubjectMatchStatus.NewSubject -> {
                        val cleanedCode = draft.code?.trim()?.ifEmpty { null }
                        val normCode = SlotKey.normalizeCode(cleanedCode)
                        val normName = SlotKey.normalizeName(trimmedName)
                        val concurrentExisting = when {
                            normCode.isNotEmpty() -> existingByCode[normCode]
                            normName.isNotEmpty() -> existingByName[normName]
                            else -> null
                        }
                        if (concurrentExisting != null) {
                            resolvedSubjectIds[draft.draftId] = concurrentExisting.id
                        } else {
                            val generatedId = UUID.randomUUID().toString()
                            resolvedSubjectIds[draft.draftId] = generatedId
                            val created = Subject(
                                id = generatedId,
                                semesterId = semesterId,
                                name = trimmedName,
                                code = cleanedCode,
                                colorArgb = draft.colorArgb,
                                instructorName = draft.instructorName?.trim()?.ifEmpty { null },
                                updatedAt = now,
                            )
                            subjectsToInsert.add(created)
                            if (normCode.isNotEmpty()) existingByCode.putIfAbsent(normCode, created)
                            if (normName.isNotEmpty()) existingByName.putIfAbsent(normName, created)
                        }
                    }
                }
            }

            if (subjectsToInsert.isNotEmpty()) {
                subjectDao.upsertAll(subjectsToInsert.map { it.toEntity() })
            }

            // DB-level deduplication inside the transaction using canonical SlotKey across
            // both already-persisted active slots and slots in this import batch.
            val activeExistingSlots = timetableSlotDao.getActiveBySemester(semesterId)
                .map { it.toDomain() }
                .filter { existing ->
                    val endDay = existing.effectiveToEpochDay
                    endDay == null || (endDay >= effectiveFromEpochDay && endDay >= existing.effectiveFromEpochDay)
                }
            val seenSlotKeys = activeExistingSlots.mapTo(HashSet()) { SlotKey.forExisting(it) }

            val slotsToInsert = ArrayList<TimetableSlot>()
            for (slotDraft in slots) {
                if (!slotDraft.isIncluded) continue
                val componentType = slotDraft.componentType ?: continue
                val resolvedSubjectId = resolvedSubjectIds[slotDraft.subjectDraftId] ?: continue
                if (slotDraft.dayOfWeek !in 1..7 || slotDraft.endTimeMinutes <= slotDraft.startTimeMinutes) {
                    continue
                }
                val slotKey = SlotKey.forPersistedSubject(
                    subjectId = resolvedSubjectId,
                    dayOfWeek = slotDraft.dayOfWeek,
                    startMinutes = slotDraft.startTimeMinutes,
                    endMinutes = slotDraft.endTimeMinutes,
                    componentType = componentType,
                )
                if (!seenSlotKeys.add(slotKey)) continue
                slotsToInsert.add(
                    TimetableSlot(
                        id = UUID.randomUUID().toString(),
                        subjectId = resolvedSubjectId,
                        componentType = componentType,
                        units = slotDraft.units.coerceIn(1, 3),
                        dayOfWeek = slotDraft.dayOfWeek,
                        startTimeMinutes = slotDraft.startTimeMinutes,
                        endTimeMinutes = slotDraft.endTimeMinutes,
                        roomNumber = slotDraft.roomNumber?.trim()?.ifEmpty { null },
                        effectiveFromEpochDay = effectiveFromEpochDay,
                        updatedAt = now,
                    ),
                )
            }

            if (slotsToInsert.isNotEmpty()) {
                timetableSlotDao.upsertAll(slotsToInsert.map { it.toEntity() })
            }

            TimetableImportResult(
                createdSubjectsCount = subjectsToInsert.size,
                createdSlotsCount = slotsToInsert.size,
            )
        }

        if (result.createdSubjectsCount > 0 || result.createdSlotsCount > 0) {
            notifySideEffects()
        }
        return result
    }

    private suspend fun notifySideEffects() {
        widgetSyncTrigger.onAttendanceMutated()
        alarmSyncTrigger.rescheduleNextAlarm()
    }
}

/** Counts of newly created subjects and timetable slots from a scanner import. */
data class TimetableImportResult(
    val createdSubjectsCount: Int,
    val createdSlotsCount: Int,
)
