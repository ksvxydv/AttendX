package io.github.ksvxydv.attendx.data

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.attendx.data.local.AttendXDatabase
import io.github.ksvxydv.attendx.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.attendx.data.repository.AttendanceRepository
import io.github.ksvxydv.attendx.data.repository.EpochClock
import io.github.ksvxydv.attendx.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.attendx.domain.model.AttendanceStatus
import io.github.ksvxydv.attendx.domain.model.ComponentType
import io.github.ksvxydv.attendx.domain.model.ExcusedPolicy
import io.github.ksvxydv.attendx.domain.model.Holiday
import io.github.ksvxydv.attendx.domain.model.Semester
import io.github.ksvxydv.attendx.domain.model.Subject
import io.github.ksvxydv.attendx.domain.model.TimetableSlot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class AttendanceRepositoryTest {

    private lateinit var database: AttendXDatabase
    private lateinit var repository: AttendanceRepository
    private var widgetCalls = 0
    private var alarmCalls = 0
    private var fakeNow = 10_000L

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AttendXDatabase::class.java,
        )
            .allowMainThreadQueries()
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()

        widgetCalls = 0
        alarmCalls = 0
        fakeNow = 10_000L

        repository = AttendanceRepository(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
            widgetSyncTrigger = object : WidgetSyncTrigger {
                override suspend fun onAttendanceMutated() {
                    widgetCalls++
                }
            },
            alarmSyncTrigger = object : AlarmSyncTrigger {
                override suspend fun rescheduleNextAlarm() {
                    alarmCalls++
                }
            },
            clock = object : EpochClock {
                override fun nowMillis(): Long = fakeNow++
            },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun mark_isIdempotentOnSlotIdAndDateEpochDay_andTriggersSideEffects() = runTest {
        val semesterId = UUID.randomUUID().toString()
        val subjectId = UUID.randomUUID().toString()
        val slotId = UUID.randomUUID().toString()
        val date = LocalDate.of(2026, 1, 5).toEpochDay()

        seedBaseData(semesterId, subjectId, slotId, date)
        val initialWidgetCalls = widgetCalls
        val initialAlarmCalls = alarmCalls

        val first = repository.mark(
            subjectId = subjectId,
            componentType = ComponentType.LAB,
            slotId = slotId,
            dateEpochDay = date,
            status = AttendanceStatus.ABSENT,
            unitsSnapshot = 2,
        )
        val second = repository.mark(
            subjectId = subjectId,
            componentType = ComponentType.LAB,
            slotId = slotId,
            dateEpochDay = date,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 2,
            note = "Corrected",
        )

        assertEquals(first.id, second.id)
        assertEquals(AttendanceStatus.PRESENT, second.status)
        assertEquals("Corrected", second.note)

        val records = repository.observeRecordsBySubject(subjectId).first()
        assertEquals(1, records.size)
        assertEquals(AttendanceStatus.PRESENT, records.single().status)
        assertEquals(initialWidgetCalls + 2, widgetCalls)
        assertEquals(initialAlarmCalls + 2, alarmCalls)
    }

    @Test
    fun unmark_removesRecordAndOnlyTriggersSideEffectsWhenDeleted() = runTest {
        val semesterId = UUID.randomUUID().toString()
        val subjectId = UUID.randomUUID().toString()
        val slotId = UUID.randomUUID().toString()
        val date = LocalDate.of(2026, 1, 5).toEpochDay()

        seedBaseData(semesterId, subjectId, slotId, date)
        repository.mark(
            subjectId = subjectId,
            componentType = ComponentType.LAB,
            slotId = slotId,
            dateEpochDay = date,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 2,
        )
        val callsBeforeUnmark = widgetCalls

        assertTrue(repository.unmark(slotId, date))
        assertEquals(callsBeforeUnmark + 1, widgetCalls)
        assertTrue(repository.observeRecordsByDate(date).first().isEmpty())

        // Unmarking an already-unmarked slot is a no-op
        assertFalse(repository.unmark(slotId, date))
        assertEquals(callsBeforeUnmark + 1, widgetCalls)
    }

    @Test
    fun markDayCancelled_marksOnlyScheduledNonHolidaySlotsForThatDay() = runTest {
        val monday = LocalDate.of(2026, 1, 5).toEpochDay()
        val tuesday = monday + 1
        val semesterId = UUID.randomUUID().toString()
        val subjectId = UUID.randomUUID().toString()
        val monSlotId = UUID.randomUUID().toString()
        val tueSlotId = UUID.randomUUID().toString()

        repository.upsertSemester(
            Semester(
                id = semesterId,
                name = "Spring",
                startDateEpochDay = monday,
                endDateEpochDay = monday + 60,
            ),
        )
        repository.upsertSubject(
            Subject(
                id = subjectId,
                semesterId = semesterId,
                name = "Networks",
                colorArgb = 0xFF009688,
            ),
        )
        repository.upsertSlot(
            TimetableSlot(
                id = monSlotId,
                subjectId = subjectId,
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.MONDAY.value,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                effectiveFromEpochDay = monday,
            ),
        )
        repository.upsertSlot(
            TimetableSlot(
                id = tueSlotId,
                subjectId = subjectId,
                componentType = ComponentType.LAB,
                units = 2,
                dayOfWeek = DayOfWeek.TUESDAY.value,
                startTimeMinutes = 600,
                endTimeMinutes = 720,
                effectiveFromEpochDay = monday,
            ),
        )

        val cancelledCount = repository.markDayCancelled(semesterId, monday)
        assertEquals(1, cancelledCount)
        val mondayRecords = repository.observeRecordsByDate(monday).first()
        assertEquals(1, mondayRecords.size)
        assertEquals(monSlotId, mondayRecords.single().slotId)
        assertEquals(AttendanceStatus.CANCELLED, mondayRecords.single().status)

        // Adding a holiday on Tuesday makes markDayCancelled(tuesday) return 0
        repository.upsertHoliday(
            Holiday(
                id = UUID.randomUUID().toString(),
                semesterId = semesterId,
                startDateEpochDay = tuesday,
                endDateEpochDay = tuesday,
                label = "Holiday",
            ),
        )
        assertEquals(0, repository.markDayCancelled(semesterId, tuesday))
    }

    @Test
    fun replaceSlot_closesOldSlotPreservingHistoryAndInsertsNewSlot() = runTest {
        val monday = LocalDate.of(2026, 1, 5).toEpochDay()
        val nextMonday = monday + 7
        val semesterId = UUID.randomUUID().toString()
        val subjectId = UUID.randomUUID().toString()
        val oldSlotId = UUID.randomUUID().toString()
        val newSlotId = UUID.randomUUID().toString()

        seedBaseData(semesterId, subjectId, oldSlotId, monday)
        repository.mark(
            subjectId = subjectId,
            componentType = ComponentType.LAB,
            slotId = oldSlotId,
            dateEpochDay = monday,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 2,
        )

        repository.replaceSlot(
            oldSlotId = oldSlotId,
            newSlot = TimetableSlot(
                id = newSlotId,
                subjectId = subjectId,
                componentType = ComponentType.LAB,
                units = 2,
                dayOfWeek = DayOfWeek.MONDAY.value,
                startTimeMinutes = 660,
                endTimeMinutes = 780,
                effectiveFromEpochDay = nextMonday,
            ),
        )

        val slots = repository.observeActiveSlots(semesterId).first()
        assertEquals(2, slots.size)
        val oldSlot = slots.first { it.id == oldSlotId }
        val newSlot = slots.first { it.id == newSlotId }
        assertEquals(nextMonday - 1L, oldSlot.effectiveToEpochDay)
        assertEquals(null, newSlot.effectiveToEpochDay)
        assertEquals(1, repository.observeRecordsBySubject(subjectId).first().size)
    }

    private suspend fun seedBaseData(
        semesterId: String,
        subjectId: String,
        slotId: String,
        startEpochDay: Long,
    ) {
        repository.upsertSemester(
            Semester(
                id = semesterId,
                name = "Spring 2026",
                startDateEpochDay = startEpochDay,
                endDateEpochDay = startEpochDay + 90,
                defaultTargetPercent = 75,
                excusedPolicy = ExcusedPolicy.EXCLUDE,
                isActive = true,
            ),
        )
        repository.upsertSubject(
            Subject(
                id = subjectId,
                semesterId = semesterId,
                name = "Databases",
                colorArgb = 0xFF3F51B5,
            ),
        )
        repository.upsertSlot(
            TimetableSlot(
                id = slotId,
                subjectId = subjectId,
                componentType = ComponentType.LAB,
                units = 2,
                dayOfWeek = LocalDate.ofEpochDay(startEpochDay).dayOfWeek.value,
                startTimeMinutes = 540,
                endTimeMinutes = 660,
                effectiveFromEpochDay = startEpochDay,
            ),
        )
    }
}
