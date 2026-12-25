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
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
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

    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private var widgetCalls = 0
    private var alarmCalls = 0
    private var fakeNow = 10_000L

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            BunkMathDatabase::class.java,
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

    @Test
    fun replaceSlot_editAfterMarkingToday_repointsRecordAndPreventsDoubleCounting() = runTest {
        val monday = LocalDate.of(2026, 1, 5).toEpochDay()
        val semesterId = UUID.randomUUID().toString()
        val subjectId = UUID.randomUUID().toString()
        val oldSlotId = UUID.randomUUID().toString()
        val newSlotId = UUID.randomUUID().toString()

        seedBaseData(semesterId, subjectId, oldSlotId, monday)
        val original = repository.mark(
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
                roomNumber = "CS-204",
                effectiveFromEpochDay = monday,
            ),
        )

        val dayRecords = repository.observeRecordsByDate(monday).first()
        assertEquals(1, dayRecords.size)
        assertEquals(original.id, dayRecords.single().id)
        assertEquals(newSlotId, dayRecords.single().slotId)
        assertEquals(2L, dayRecords.sumOf { it.unitsSnapshot.toLong() })

        // Re-marking the replacement slot updates the same record instead of double counting.
        val updated = repository.mark(
            subjectId = subjectId,
            componentType = ComponentType.LAB,
            slotId = newSlotId,
            dateEpochDay = monday,
            status = AttendanceStatus.ABSENT,
            unitsSnapshot = 2,
        )
        assertEquals(original.id, updated.id)
        val afterRemark = repository.observeRecordsByDate(monday).first()
        assertEquals(1, afterRemark.size)
        assertEquals(AttendanceStatus.ABSENT, afterRemark.single().status)
        assertEquals(2L, afterRemark.sumOf { it.unitsSnapshot.toLong() })
    }

    @Test
    fun replaceSlot_editTwiceInSameDay_keepsSingleRecordOnLatestSlot() = runTest {
        val monday = LocalDate.of(2026, 1, 5).toEpochDay()
        val semesterId = UUID.randomUUID().toString()
        val subjectId = UUID.randomUUID().toString()
        val slot1 = UUID.randomUUID().toString()
        val slot2 = UUID.randomUUID().toString()
        val slot3 = UUID.randomUUID().toString()

        seedBaseData(semesterId, subjectId, slot1, monday)
        val original = repository.mark(
            subjectId = subjectId,
            componentType = ComponentType.LAB,
            slotId = slot1,
            dateEpochDay = monday,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 2,
        )

        repository.replaceSlot(
            oldSlotId = slot1,
            newSlot = TimetableSlot(
                id = slot2,
                subjectId = subjectId,
                componentType = ComponentType.LAB,
                units = 2,
                dayOfWeek = DayOfWeek.MONDAY.value,
                startTimeMinutes = 600,
                endTimeMinutes = 720,
                effectiveFromEpochDay = monday,
            ),
        )
        repository.replaceSlot(
            oldSlotId = slot2,
            newSlot = TimetableSlot(
                id = slot3,
                subjectId = subjectId,
                componentType = ComponentType.LAB,
                units = 2,
                dayOfWeek = DayOfWeek.MONDAY.value,
                startTimeMinutes = 720,
                endTimeMinutes = 840,
                effectiveFromEpochDay = monday,
            ),
        )

        val dayRecords = repository.observeRecordsByDate(monday).first()
        assertEquals(1, dayRecords.size)
        assertEquals(original.id, dayRecords.single().id)
        assertEquals(slot3, dayRecords.single().slotId)
        assertEquals(2L, dayRecords.sumOf { it.unitsSnapshot.toLong() })

        val slots = repository.observeActiveSlots(semesterId).first().associateBy { it.id }
        assertEquals(monday - 1L, slots.getValue(slot1).effectiveToEpochDay)
        assertEquals(monday - 1L, slots.getValue(slot2).effectiveToEpochDay)
        assertEquals(null, slots.getValue(slot3).effectiveToEpochDay)
    }

    @Test
    fun replaceSlot_futureEffectiveSlot_preservesTodayRecordOnOldAndMovesFutureOnly() = runTest {
        val monday = LocalDate.of(2026, 1, 5).toEpochDay()
        val nextMonday = monday + 7L
        val semesterId = UUID.randomUUID().toString()
        val subjectId = UUID.randomUUID().toString()
        val oldSlotId = UUID.randomUUID().toString()
        val newSlotId = UUID.randomUUID().toString()

        seedBaseData(semesterId, subjectId, oldSlotId, monday)
        val todayRec = repository.mark(
            subjectId = subjectId,
            componentType = ComponentType.LAB,
            slotId = oldSlotId,
            dateEpochDay = monday,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 2,
        )
        val futureRec = repository.mark(
            subjectId = subjectId,
            componentType = ComponentType.LAB,
            slotId = oldSlotId,
            dateEpochDay = nextMonday,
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

        val allRecords = repository.observeRecordsBySubject(subjectId).first()
        assertEquals(2, allRecords.size)
        assertEquals(oldSlotId, allRecords.first { it.id == todayRec.id }.slotId)
        assertEquals(newSlotId, allRecords.first { it.id == futureRec.id }.slotId)
        assertEquals(4L, allRecords.sumOf { it.unitsSnapshot.toLong() })
    }

    @Test
    fun removeOrCloseSlot_deleteAfterMarkingToday_closesAtYesterdayWithoutExtending() = runTest {
        val monday = LocalDate.of(2026, 1, 5).toEpochDay()
        val semesterId = UUID.randomUUID().toString()
        val subjectId = UUID.randomUUID().toString()
        val slotId = UUID.randomUUID().toString()

        seedBaseData(semesterId, subjectId, slotId, monday - 7L)
        repository.mark(
            subjectId = subjectId,
            componentType = ComponentType.LAB,
            slotId = slotId,
            dateEpochDay = monday,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 2,
        )
        val slot = repository.getSlotById(slotId)!!

        repository.removeOrCloseSlot(slot = slot, todayEpochDay = monday)

        val updatedSlot = repository.getSlotById(slotId)!!
        assertEquals(monday - 1L, updatedSlot.effectiveToEpochDay)
        val dayRecords = repository.observeRecordsByDate(monday).first()
        assertEquals(1, dayRecords.size)
        assertEquals(2L, dayRecords.sumOf { it.unitsSnapshot.toLong() })
    }

    @Test
    fun removeOrCloseSlot_withFutureRecord_doesNotExtendEffectiveToPastYesterday() = runTest {
        val monday = LocalDate.of(2026, 1, 5).toEpochDay()
        val nextMonday = monday + 7L
        val semesterId = UUID.randomUUID().toString()
        val subjectId = UUID.randomUUID().toString()
        val slotId = UUID.randomUUID().toString()

        seedBaseData(semesterId, subjectId, slotId, monday - 7L)
        repository.mark(
            subjectId = subjectId,
            componentType = ComponentType.LAB,
            slotId = slotId,
            dateEpochDay = nextMonday,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 2,
        )
        val slot = repository.getSlotById(slotId)!!

        repository.removeOrCloseSlot(slot = slot, todayEpochDay = monday)

        val updatedSlot = repository.getSlotById(slotId)!!
        assertEquals(monday - 1L, updatedSlot.effectiveToEpochDay)
        assertEquals(1, repository.observeRecordsByDate(nextMonday).first().size)
    }

    @Test
    fun upsertBaseline_triggersWidgetAndAlarmSyncSideEffects() = runTest {
        val semesterId = UUID.randomUUID().toString()
        val subjectId = UUID.randomUUID().toString()
        val slotId = UUID.randomUUID().toString()
        val date = LocalDate.of(2026, 1, 5).toEpochDay()

        seedBaseData(semesterId, subjectId, slotId, date)
        val initialWidgetCalls = widgetCalls
        val initialAlarmCalls = alarmCalls

        repository.upsertBaseline(
            SubjectBaseline(
                subjectId = subjectId,
                componentType = ComponentType.LECTURE,
                attendedUnits = 4,
                totalUnits = 5,
            ),
        )

        assertEquals(initialWidgetCalls + 1, widgetCalls)
        assertEquals(initialAlarmCalls + 1, alarmCalls)
    }

    @Test
    fun saveSubjectWithBaselines_triggersWidgetAndAlarmSyncSideEffects() = runTest {
        val semesterId = UUID.randomUUID().toString()
        val subjectId = UUID.randomUUID().toString()
        val date = LocalDate.of(2026, 1, 5).toEpochDay()

        repository.upsertSemester(
            Semester(
                id = semesterId,
                name = "Spring 2026",
                startDateEpochDay = date,
                endDateEpochDay = date + 90,
                isActive = true,
            ),
        )
        val initialWidgetCalls = widgetCalls
        val initialAlarmCalls = alarmCalls

        repository.saveSubjectWithBaselines(
            subject = Subject(
                id = subjectId,
                semesterId = semesterId,
                name = "OS",
                colorArgb = 0xFF111215,
            ),
            baselines = listOf(
                SubjectBaseline(
                    subjectId = subjectId,
                    componentType = ComponentType.LECTURE,
                    attendedUnits = 3,
                    totalUnits = 4,
                ),
            ),
        )

        assertEquals(initialWidgetCalls + 1, widgetCalls)
        assertEquals(initialAlarmCalls + 1, alarmCalls)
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
