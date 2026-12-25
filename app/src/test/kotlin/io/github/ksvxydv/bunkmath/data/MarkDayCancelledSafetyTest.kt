package io.github.ksvxydv.bunkmath.data

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class MarkDayCancelledSafetyTest {

    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private val monday = LocalDate.of(2026, 9, 7)
    private val mondayDay = monday.toEpochDay()
    private val semesterId = "sem-1"

    @Before
    fun setUp() = runTest {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            BunkMathDatabase::class.java,
        )
            .allowMainThreadQueries()
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()

        repository = AttendanceRepository(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
            widgetSyncTrigger = object : WidgetSyncTrigger {
                override suspend fun onAttendanceMutated() = Unit
            },
            alarmSyncTrigger = object : AlarmSyncTrigger {
                override suspend fun rescheduleNextAlarm() = Unit
            },
            clock = object : EpochClock {
                override fun nowMillis(): Long = 1_000L
            },
        )

        repository.upsertSemester(
            Semester(semesterId, "Fall 2026", mondayDay, mondayDay + 60, isActive = true),
        )
        repository.upsertSubject(Subject("sub-1", semesterId, "Algorithms", colorArgb = 0xFF111215))
        repository.upsertSlot(
            TimetableSlot("slot-1", "sub-1", ComponentType.LECTURE, 1, monday.dayOfWeek.value, 540, 600, effectiveFromEpochDay = mondayDay),
        )
        repository.upsertSlot(
            TimetableSlot("slot-2", "sub-1", ComponentType.LECTURE, 1, monday.dayOfWeek.value, 600, 660, effectiveFromEpochDay = mondayDay),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun markDayCancelled_defaultPreservesExistingMarksAndUndoRestoresUnmarked() = runTest {
        repository.mark("sub-1", ComponentType.LECTURE, "slot-1", mondayDay, AttendanceStatus.PRESENT, 1)

        val snapshot = repository.markDayCancelledWithSnapshot(semesterId, mondayDay, overwriteExisting = false)
        assertEquals(1, snapshot.updatedCount)
        assertEquals(listOf("slot-2"), snapshot.affectedSlotIds)
        assertEquals(AttendanceStatus.PRESENT, repository.getRecordBySlotAndDate("slot-1", mondayDay)?.status)
        assertEquals(AttendanceStatus.CANCELLED, repository.getRecordBySlotAndDate("slot-2", mondayDay)?.status)

        repository.restoreDaySnapshot(snapshot)
        assertEquals(AttendanceStatus.PRESENT, repository.getRecordBySlotAndDate("slot-1", mondayDay)?.status)
        assertNull(repository.getRecordBySlotAndDate("slot-2", mondayDay))
    }

    @Test
    fun markDayCancelled_overwriteAllThenUndoRestoresExactPriorStatuses() = runTest {
        repository.mark("sub-1", ComponentType.LECTURE, "slot-1", mondayDay, AttendanceStatus.ABSENT, 1)

        val snapshot = repository.markDayCancelledWithSnapshot(semesterId, mondayDay, overwriteExisting = true)
        assertEquals(2, snapshot.updatedCount)
        assertEquals(AttendanceStatus.CANCELLED, repository.getRecordBySlotAndDate("slot-1", mondayDay)?.status)
        assertEquals(AttendanceStatus.CANCELLED, repository.getRecordBySlotAndDate("slot-2", mondayDay)?.status)

        repository.restoreDaySnapshot(snapshot)
        assertEquals(AttendanceStatus.ABSENT, repository.getRecordBySlotAndDate("slot-1", mondayDay)?.status)
        assertNull(repository.getRecordBySlotAndDate("slot-2", mondayDay))
    }
}
