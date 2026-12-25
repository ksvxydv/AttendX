package io.github.ksvxydv.bunkmath.data.repository

import io.github.ksvxydv.bunkmath.data.local.dao.AttendanceRecordDao
import io.github.ksvxydv.bunkmath.data.local.dao.HolidayDao
import io.github.ksvxydv.bunkmath.data.local.dao.SemesterDao
import io.github.ksvxydv.bunkmath.data.local.dao.SubjectDao
import io.github.ksvxydv.bunkmath.data.local.dao.TimetableSlotDao
import io.github.ksvxydv.bunkmath.data.mapper.toDomain
import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Read-only snapshot reader over Room DAOs for platform components (`AlarmScheduler`,
 * `ClassEndAlarmReceiver`, and `AttendanceWidget`) without introducing DI cycles with
 * [AttendanceRepository]'s side-effect triggers.
 */
@Singleton
class AttendanceSnapshotReader @Inject constructor(
    private val semesterDao: SemesterDao,
    private val subjectDao: SubjectDao,
    private val timetableSlotDao: TimetableSlotDao,
    private val attendanceRecordDao: AttendanceRecordDao,
    private val holidayDao: HolidayDao,
) {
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
}
