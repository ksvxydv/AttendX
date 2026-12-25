package io.github.ksvxydv.bunkmath.data.debug

import androidx.room.withTransaction
import io.github.ksvxydv.bunkmath.BuildConfig
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.local.dao.AttendanceRecordDao
import io.github.ksvxydv.bunkmath.data.local.dao.HolidayDao
import io.github.ksvxydv.bunkmath.data.local.dao.SemesterDao
import io.github.ksvxydv.bunkmath.data.local.dao.SubjectDao
import io.github.ksvxydv.bunkmath.data.local.dao.TimetableSlotDao
import io.github.ksvxydv.bunkmath.data.mapper.toEntity
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.DateProvider
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.TimetableExpander
import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import java.time.DayOfWeek
import javax.inject.Inject
import javax.inject.Singleton

/** Summary returned after seeding debug sample data. */
data class DebugSeedResult(
    val semesterName: String,
    val subjectCount: Int,
    val recordCount: Int,
    val holidayCount: Int,
)

/**
 * Debug-only seeder generating 30 days of realistic attendance records, weighted labs,
 * holidays, and edge-case subjects (safe, recoverable, shortfall, and 0-logged-classes).
 *
 * Strictly gated behind [BuildConfig.DEBUG]; no-ops in release builds.
 */
@Singleton
class DebugSampleDataSeeder internal constructor(
    private val database: BunkMathDatabase,
    private val semesterDao: SemesterDao,
    private val subjectDao: SubjectDao,
    private val timetableSlotDao: TimetableSlotDao,
    private val attendanceRecordDao: AttendanceRecordDao,
    private val holidayDao: HolidayDao,
    private val widgetSyncTrigger: WidgetSyncTrigger,
    private val alarmSyncTrigger: AlarmSyncTrigger,
    private val dateProvider: DateProvider,
    private val clock: EpochClock,
    private val isDebugBuild: Boolean,
) {

    @Inject
    constructor(
        database: BunkMathDatabase,
        semesterDao: SemesterDao,
        subjectDao: SubjectDao,
        timetableSlotDao: TimetableSlotDao,
        attendanceRecordDao: AttendanceRecordDao,
        holidayDao: HolidayDao,
        widgetSyncTrigger: WidgetSyncTrigger,
        alarmSyncTrigger: AlarmSyncTrigger,
        dateProvider: DateProvider,
        clock: EpochClock,
    ) : this(
        database = database,
        semesterDao = semesterDao,
        subjectDao = subjectDao,
        timetableSlotDao = timetableSlotDao,
        attendanceRecordDao = attendanceRecordDao,
        holidayDao = holidayDao,
        widgetSyncTrigger = widgetSyncTrigger,
        alarmSyncTrigger = alarmSyncTrigger,
        dateProvider = dateProvider,
        clock = clock,
        isDebugBuild = BuildConfig.DEBUG,
    )

    suspend fun seed30DaysSampleData(): DebugSeedResult? {
        if (!isDebugBuild) return null

        val today = dateProvider.todayEpochDay()
        val now = clock.nowMillis()
        val startDay = today - 35L
        val endDay = today + 25L

        val semester = Semester(
            id = SAMPLE_SEMESTER_ID,
            name = "Sample Fall (30d)",
            startDateEpochDay = startDay,
            endDateEpochDay = endDay,
            defaultTargetPercent = 75,
            excusedPolicy = ExcusedPolicy.EXCLUDE,
            isActive = true,
            updatedAt = now,
        )

        val subjects = listOf(
            Subject(
                id = SUB_ALGO_ID,
                semesterId = SAMPLE_SEMESTER_ID,
                name = "Algorithms",
                code = "CS301",
                colorArgb = 0xFF00506E,
                targetPercentOverride = null,
                instructorName = "Dr. Rao",
                meetingUrl = "https://meet.example.com/cs301",
                updatedAt = now,
            ),
            Subject(
                id = SUB_OS_ID,
                semesterId = SAMPLE_SEMESTER_ID,
                name = "Operating Systems",
                code = "CS304",
                colorArgb = 0xFFEF6C00,
                targetPercentOverride = 75,
                instructorName = "Prof. Iyer",
                updatedAt = now,
            ),
            Subject(
                id = SUB_NETWORKS_ID,
                semesterId = SAMPLE_SEMESTER_ID,
                name = "Computer Networks",
                code = "CS308",
                colorArgb = 0xFFC62828,
                targetPercentOverride = 85,
                instructorName = "Dr. Nair",
                updatedAt = now,
            ),
            Subject(
                id = SUB_ETHICS_ID,
                semesterId = SAMPLE_SEMESTER_ID,
                name = "Professional Ethics",
                code = "HS201",
                colorArgb = 0xFF2E7D32,
                targetPercentOverride = null,
                instructorName = "Dr. Sen",
                updatedAt = now,
            ),
        )

        val baselines = listOf(
            SubjectBaseline(
                subjectId = SUB_ALGO_ID,
                componentType = ComponentType.LECTURE,
                attendedUnits = 4,
                totalUnits = 5,
                updatedAt = now,
            ),
        )

        val slots = listOf(
            // Algorithms: Mon/Wed/Fri Lecture + Thu Practical -> Safe / On track
            TimetableSlot(
                id = "sample-slot-algo-mon",
                subjectId = SUB_ALGO_ID,
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.MONDAY.value,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                roomNumber = "LH-101",
                effectiveFromEpochDay = startDay,
                updatedAt = now,
            ),
            TimetableSlot(
                id = "sample-slot-algo-wed",
                subjectId = SUB_ALGO_ID,
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.WEDNESDAY.value,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                roomNumber = "LH-101",
                effectiveFromEpochDay = startDay,
                updatedAt = now,
            ),
            TimetableSlot(
                id = "sample-slot-algo-fri",
                subjectId = SUB_ALGO_ID,
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.FRIDAY.value,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                roomNumber = "LH-101",
                effectiveFromEpochDay = startDay,
                updatedAt = now,
            ),
            TimetableSlot(
                id = "sample-slot-algo-thu-lab",
                subjectId = SUB_ALGO_ID,
                componentType = ComponentType.LAB,
                units = 1,
                dayOfWeek = DayOfWeek.THURSDAY.value,
                startTimeMinutes = 840,
                endTimeMinutes = 960,
                roomNumber = "Lab-A",
                effectiveFromEpochDay = startDay,
                updatedAt = now,
            ),
            // Operating Systems: Tue/Thu Lecture + Mon Practical -> Behind target, recoverable
            TimetableSlot(
                id = "sample-slot-os-tue",
                subjectId = SUB_OS_ID,
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.TUESDAY.value,
                startTimeMinutes = 600,
                endTimeMinutes = 660,
                roomNumber = "LH-204",
                effectiveFromEpochDay = startDay,
                updatedAt = now,
            ),
            TimetableSlot(
                id = "sample-slot-os-thu",
                subjectId = SUB_OS_ID,
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.THURSDAY.value,
                startTimeMinutes = 600,
                endTimeMinutes = 660,
                roomNumber = "LH-204",
                effectiveFromEpochDay = startDay,
                updatedAt = now,
            ),
            TimetableSlot(
                id = "sample-slot-os-mon-lab",
                subjectId = SUB_OS_ID,
                componentType = ComponentType.LAB,
                units = 1,
                dayOfWeek = DayOfWeek.MONDAY.value,
                startTimeMinutes = 900,
                endTimeMinutes = 1020,
                roomNumber = "SysLab",
                effectiveFromEpochDay = startDay,
                updatedAt = now,
            ),
            // Computer Networks: Wed Tutorial (1u) + Fri Lecture (1u), 85% target -> Shortfall warning
            TimetableSlot(
                id = "sample-slot-net-wed",
                subjectId = SUB_NETWORKS_ID,
                componentType = ComponentType.TUTORIAL,
                units = 1,
                dayOfWeek = DayOfWeek.WEDNESDAY.value,
                startTimeMinutes = 660,
                endTimeMinutes = 720,
                roomNumber = "TR-3",
                effectiveFromEpochDay = startDay,
                updatedAt = now,
            ),
            TimetableSlot(
                id = "sample-slot-net-fri",
                subjectId = SUB_NETWORKS_ID,
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.FRIDAY.value,
                startTimeMinutes = 660,
                endTimeMinutes = 720,
                roomNumber = "LH-105",
                effectiveFromEpochDay = startDay,
                updatedAt = now,
            ),
            // Professional Ethics: Thu Lecture starting today -> 0 logged classes edge case
            TimetableSlot(
                id = "sample-slot-ethics-thu",
                subjectId = SUB_ETHICS_ID,
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.THURSDAY.value,
                startTimeMinutes = 780,
                endTimeMinutes = 840,
                roomNumber = "SH-1",
                effectiveFromEpochDay = today,
                updatedAt = now,
            ),
        )

        val holidays = listOf(
            Holiday(
                id = "sample-holiday-past",
                semesterId = SAMPLE_SEMESTER_ID,
                startDateEpochDay = today - 14L,
                endDateEpochDay = today - 13L,
                label = "Mid-Term Break",
                updatedAt = now,
            ),
            Holiday(
                id = "sample-holiday-upcoming",
                semesterId = SAMPLE_SEMESTER_ID,
                startDateEpochDay = today + 7L,
                endDateEpochDay = today + 9L,
                label = "Spring Break",
                updatedAt = now,
            ),
        )

        val historyOccurrences = TimetableExpander.expand(
            slots = slots,
            holidays = holidays,
            fromEpochDay = today - 30L,
            toEpochDay = today - 1L,
        )

        val algoCounters = mutableMapOf<String, Int>()
        val records = historyOccurrences.mapIndexedNotNull { index, occ ->
            val subId = occ.slot.subjectId
            if (subId == SUB_ETHICS_ID) return@mapIndexedNotNull null

            val seq = (algoCounters[subId] ?: 0)
            algoCounters[subId] = seq + 1

            val status = when (subId) {
                SUB_ALGO_ID -> when {
                    seq == 2 || seq == 7 -> AttendanceStatus.ABSENT
                    seq == 5 -> AttendanceStatus.EXCUSED
                    seq == 9 -> AttendanceStatus.CANCELLED
                    else -> AttendanceStatus.PRESENT
                }
                SUB_OS_ID -> when {
                    seq in listOf(1, 2, 4, 6) -> AttendanceStatus.ABSENT
                    seq == 7 -> AttendanceStatus.CANCELLED
                    else -> AttendanceStatus.PRESENT
                }
                SUB_NETWORKS_ID -> when {
                    seq % 2 == 0 -> AttendanceStatus.ABSENT
                    else -> AttendanceStatus.PRESENT
                }
                else -> AttendanceStatus.PRESENT
            }

            AttendanceRecord(
                id = "sample-rec-$index",
                subjectId = subId,
                componentType = occ.slot.componentType,
                slotId = occ.slot.id,
                dateEpochDay = occ.epochDay,
                status = status,
                unitsSnapshot = occ.slot.units,
                note = if (status == AttendanceStatus.EXCUSED) "Club duty" else null,
                updatedAt = now,
            )
        }

        database.withTransaction {
            semesterDao.deleteById(SAMPLE_SEMESTER_ID)
            semesterDao.clearActive(now)
            semesterDao.upsert(semester.toEntity())
            subjects.forEach { subjectDao.upsert(it.toEntity()) }
            baselines.forEach { subjectDao.upsertBaseline(it.toEntity()) }
            slots.forEach { timetableSlotDao.upsert(it.toEntity()) }
            holidays.forEach { holidayDao.upsert(it.toEntity()) }
            records.forEach { attendanceRecordDao.upsert(it.toEntity()) }
        }

        widgetSyncTrigger.onAttendanceMutated()
        alarmSyncTrigger.rescheduleNextAlarm()

        return DebugSeedResult(
            semesterName = semester.name,
            subjectCount = subjects.size,
            recordCount = records.size,
            holidayCount = holidays.size,
        )
    }

    companion object {
        const val SAMPLE_SEMESTER_ID: String = "debug-sample-semester-30d"
        const val SUB_ALGO_ID: String = "sample-sub-algorithms"
        const val SUB_OS_ID: String = "sample-sub-os"
        const val SUB_NETWORKS_ID: String = "sample-sub-networks"
        const val SUB_ETHICS_ID: String = "sample-sub-ethics"
    }
}
