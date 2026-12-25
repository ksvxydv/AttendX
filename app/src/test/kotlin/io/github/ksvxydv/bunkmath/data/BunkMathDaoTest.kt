package io.github.ksvxydv.bunkmath.data

import android.app.Application
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.local.entity.AttendanceRecordEntity
import io.github.ksvxydv.bunkmath.data.local.entity.HolidayEntity
import io.github.ksvxydv.bunkmath.data.local.entity.SemesterEntity
import io.github.ksvxydv.bunkmath.data.local.entity.SubjectBaselineEntity
import io.github.ksvxydv.bunkmath.data.local.entity.SubjectEntity
import io.github.ksvxydv.bunkmath.data.local.entity.TimetableSlotEntity
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class BunkMathDaoTest {

    private lateinit var database: BunkMathDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            BunkMathDatabase::class.java,
        )
            .allowMainThreadQueries()
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun allSixEntities_roundtripWithStringUuidsAndQueries() = runTest {
        val semesterId = UUID.randomUUID().toString()
        val subjectId = UUID.randomUUID().toString()
        val slotId = UUID.randomUUID().toString()
        val recordId = UUID.randomUUID().toString()
        val holidayId = UUID.randomUUID().toString()

        database.semesterDao().upsert(
            SemesterEntity(
                id = semesterId,
                name = "Spring 2026",
                startDateEpochDay = 20454L,
                endDateEpochDay = 20574L,
                defaultTargetPercent = 75,
                excusedPolicy = ExcusedPolicy.EXCLUDE,
                isActive = true,
                updatedAt = 1000L,
            ),
        )
        database.subjectDao().upsert(
            SubjectEntity(
                id = subjectId,
                semesterId = semesterId,
                name = "Operating Systems",
                code = "CS301",
                colorArgb = 0xFF2962FF,
                targetPercentOverride = 80,
                instructorName = "Dr. Ada",
                meetingUrl = "https://meet.example.com/os",
                isArchived = false,
                updatedAt = 1001L,
            ),
        )
        database.subjectDao().upsertBaseline(
            SubjectBaselineEntity(
                subjectId = subjectId,
                componentType = ComponentType.LAB,
                attendedUnits = 4,
                totalUnits = 6,
                updatedAt = 1002L,
            ),
        )
        database.timetableSlotDao().upsert(
            TimetableSlotEntity(
                id = slotId,
                subjectId = subjectId,
                componentType = ComponentType.LAB,
                units = 2,
                dayOfWeek = 1,
                startTimeMinutes = 540,
                endTimeMinutes = 660,
                roomNumber = "Lab-2",
                effectiveFromEpochDay = 20454L,
                effectiveToEpochDay = null,
                updatedAt = 1003L,
            ),
        )
        database.attendanceRecordDao().upsert(
            AttendanceRecordEntity(
                id = recordId,
                subjectId = subjectId,
                componentType = ComponentType.LAB,
                slotId = slotId,
                dateEpochDay = 20455L,
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 2,
                note = "First lab",
                updatedAt = 1004L,
            ),
        )
        database.holidayDao().upsert(
            HolidayEntity(
                id = holidayId,
                semesterId = semesterId,
                startDateEpochDay = 20470L,
                endDateEpochDay = 20472L,
                label = "Break",
                updatedAt = 1005L,
            ),
        )

        assertEquals(semesterId, database.semesterDao().getActive()?.id)
        assertEquals(1, database.subjectDao().observeBySemester(semesterId).first().size)
        assertEquals(
            4,
            database.subjectDao().getBaseline(subjectId, ComponentType.LAB)?.attendedUnits,
        )
        assertEquals(slotId, database.timetableSlotDao().getById(slotId)?.id)
        assertEquals(
            AttendanceStatus.PRESENT,
            database.attendanceRecordDao().getBySlotAndDate(slotId, 20455L)?.status,
        )
        assertEquals(holidayId, database.holidayDao().getBySemester(semesterId).single().id)
    }

    @Test(expected = SQLiteConstraintException::class)
    fun attendanceRecord_enforcesUniqueSlotIdAndDateEpochDay() = runTest {
        val semesterId = seedSemester()
        val subjectId = seedSubject(semesterId)
        val slotId = seedSlot(subjectId)

        database.attendanceRecordDao().insertStrict(
            AttendanceRecordEntity(
                id = UUID.randomUUID().toString(),
                subjectId = subjectId,
                componentType = ComponentType.LECTURE,
                slotId = slotId,
                dateEpochDay = 20460L,
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 1,
                note = null,
                updatedAt = 100L,
            ),
        )

        // Second insert with same (slotId, dateEpochDay) must fail the UNIQUE index constraint
        database.attendanceRecordDao().insertStrict(
            AttendanceRecordEntity(
                id = UUID.randomUUID().toString(),
                subjectId = subjectId,
                componentType = ComponentType.LECTURE,
                slotId = slotId,
                dateEpochDay = 20460L,
                status = AttendanceStatus.ABSENT,
                unitsSnapshot = 1,
                note = null,
                updatedAt = 101L,
            ),
        )
    }

    @Test
    fun attendanceRecord_allowsMultipleExtraClassesWithNullSlotIdOnSameDate() = runTest {
        val semesterId = seedSemester()
        val subjectId = seedSubject(semesterId)

        database.attendanceRecordDao().insertStrict(
            AttendanceRecordEntity(
                id = UUID.randomUUID().toString(),
                subjectId = subjectId,
                componentType = ComponentType.LECTURE,
                slotId = null,
                dateEpochDay = 20460L,
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 1,
                note = "Extra class 1",
                updatedAt = 100L,
            ),
        )
        database.attendanceRecordDao().insertStrict(
            AttendanceRecordEntity(
                id = UUID.randomUUID().toString(),
                subjectId = subjectId,
                componentType = ComponentType.LAB,
                slotId = null,
                dateEpochDay = 20460L,
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 2,
                note = "Extra lab",
                updatedAt = 101L,
            ),
        )

        val records = database.attendanceRecordDao().observeByDate(20460L).first()
        assertEquals(2, records.size)
    }

    @Test
    fun unmark_deletesRecordRatherThanStoringUnmarked() = runTest {
        val semesterId = seedSemester()
        val subjectId = seedSubject(semesterId)
        val slotId = seedSlot(subjectId)

        database.attendanceRecordDao().upsert(
            AttendanceRecordEntity(
                id = UUID.randomUUID().toString(),
                subjectId = subjectId,
                componentType = ComponentType.LECTURE,
                slotId = slotId,
                dateEpochDay = 20460L,
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 1,
                note = null,
                updatedAt = 100L,
            ),
        )
        assertNotNull(database.attendanceRecordDao().getBySlotAndDate(slotId, 20460L))

        val deleted = database.attendanceRecordDao().deleteBySlotAndDate(slotId, 20460L)
        assertEquals(1, deleted)
        assertNull(database.attendanceRecordDao().getBySlotAndDate(slotId, 20460L))
        assertTrue(database.attendanceRecordDao().observeByDate(20460L).first().isEmpty())
    }

    @Test
    fun cascadeDeleteSemester_clearsAllChildEntities() = runTest {
        val semesterId = seedSemester()
        val subjectId = seedSubject(semesterId)
        val slotId = seedSlot(subjectId)
        database.subjectDao().upsertBaseline(
            SubjectBaselineEntity(subjectId, ComponentType.LECTURE, 1, 2, 100L),
        )
        database.attendanceRecordDao().upsert(
            AttendanceRecordEntity(
                id = UUID.randomUUID().toString(),
                subjectId = subjectId,
                componentType = ComponentType.LECTURE,
                slotId = slotId,
                dateEpochDay = 20460L,
                status = AttendanceStatus.EXCUSED,
                unitsSnapshot = 1,
                note = null,
                updatedAt = 100L,
            ),
        )
        database.holidayDao().upsert(
            HolidayEntity(UUID.randomUUID().toString(), semesterId, 20465L, 20465L, "Holiday", 100L),
        )

        database.semesterDao().deleteById(semesterId)

        assertTrue(database.subjectDao().observeBySemester(semesterId).first().isEmpty())
        assertTrue(database.timetableSlotDao().observeBySubject(subjectId).first().isEmpty())
        assertTrue(database.attendanceRecordDao().observeBySubject(subjectId).first().isEmpty())
        assertTrue(database.holidayDao().getBySemester(semesterId).isEmpty())
    }

    private suspend fun seedSemester(): String {
        val id = UUID.randomUUID().toString()
        database.semesterDao().upsert(
            SemesterEntity(
                id = id,
                name = "Sem",
                startDateEpochDay = 20450L,
                endDateEpochDay = 20550L,
                defaultTargetPercent = 75,
                excusedPolicy = ExcusedPolicy.EXCLUDE,
                isActive = true,
                updatedAt = 100L,
            ),
        )
        return id
    }

    private suspend fun seedSubject(semesterId: String): String {
        val id = UUID.randomUUID().toString()
        database.subjectDao().upsert(
            SubjectEntity(
                id = id,
                semesterId = semesterId,
                name = "Algorithms",
                code = null,
                colorArgb = 0xFF0000FF,
                targetPercentOverride = null,
                instructorName = null,
                meetingUrl = null,
                isArchived = false,
                updatedAt = 100L,
            ),
        )
        return id
    }

    private suspend fun seedSlot(subjectId: String): String {
        val id = UUID.randomUUID().toString()
        database.timetableSlotDao().upsert(
            TimetableSlotEntity(
                id = id,
                subjectId = subjectId,
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = 1,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                roomNumber = null,
                effectiveFromEpochDay = 20450L,
                effectiveToEpochDay = null,
                updatedAt = 100L,
            ),
        )
        return id
    }
}
