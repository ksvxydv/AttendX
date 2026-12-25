package io.github.ksvxydv.bunkmath.platform.alarm

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.mapper.toEntity
import io.github.ksvxydv.bunkmath.data.repository.AttendanceSnapshotReader
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class AlarmChainPhase1Test {

    private lateinit var database: BunkMathDatabase
    private lateinit var reader: AttendanceSnapshotReader
    private val zone = ZoneOffset.UTC
    private val monday = LocalDate.of(2026, 9, 7)
    private val mondayDay = monday.toEpochDay()
    private val semester = Semester(
        id = "sem-1",
        name = "Fall 2026",
        startDateEpochDay = mondayDay,
        endDateEpochDay = mondayDay + 60L,
        isActive = true,
    )

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            BunkMathDatabase::class.java,
        )
            .allowMainThreadQueries()
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
        reader = AttendanceSnapshotReader(
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun findNext_returnsAllOccurrencesEndingAtSameEarliestMinute() {
        val slotA = TimetableSlot(
            id = "slot-a",
            subjectId = "sub-a",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = monday.dayOfWeek.value,
            startTimeMinutes = 9 * 60,
            endTimeMinutes = 10 * 60,
            effectiveFromEpochDay = mondayDay,
        )
        val slotB = TimetableSlot(
            id = "slot-b",
            subjectId = "sub-b",
            componentType = ComponentType.TUTORIAL,
            units = 1,
            dayOfWeek = monday.dayOfWeek.value,
            startTimeMinutes = 9 * 60,
            endTimeMinutes = 10 * 60,
            effectiveFromEpochDay = mondayDay,
        )
        val slotLater = TimetableSlot(
            id = "slot-later",
            subjectId = "sub-c",
            componentType = ComponentType.LAB,
            units = 2,
            dayOfWeek = monday.dayOfWeek.value,
            startTimeMinutes = 10 * 60,
            endTimeMinutes = 12 * 60,
            effectiveFromEpochDay = mondayDay,
        )

        val nowMillis = monday.atTime(8, 30).atZone(zone).toInstant().toEpochMilli()
        val next = NextClassEndFinder.findNext(
            semester = semester,
            slots = listOf(slotA, slotB, slotLater),
            holidays = emptyList(),
            records = emptyList(),
            nowMillis = nowMillis,
            zoneId = zone,
        )

        assertNotNull(next)
        assertEquals(listOf("slot-a", "slot-b"), next!!.occurrences.map { it.slot.id }.sorted())
    }

    @Test
    fun classEndAlarmReceiver_isolatesPerOccurrenceFaultAndAlwaysRearmsNextAlarmInFinally() = runTest {
        database.semesterDao().upsert(semester.toEntity())
        database.subjectDao().upsert(Subject("sub-a", semester.id, "Math", colorArgb = 0xFF111215).toEntity())
        database.subjectDao().upsert(Subject("sub-b", semester.id, "CS", colorArgb = 0xFF3F4652).toEntity())
        database.timetableSlotDao().upsert(
            TimetableSlot("slot-a", "sub-a", ComponentType.LECTURE, 1, monday.dayOfWeek.value, 540, 600, effectiveFromEpochDay = mondayDay).toEntity(),
        )
        database.timetableSlotDao().upsert(
            TimetableSlot("slot-b", "sub-b", ComponentType.LECTURE, 1, monday.dayOfWeek.value, 540, 600, effectiveFromEpochDay = mondayDay).toEntity(),
        )

        val notified = mutableListOf<String>()
        var rescheduleCalled = 0

        ClassEndAlarmReceiver.handleAlarmGroup(
            slotIds = listOf("slot-a", "slot-b"),
            dateEpochDay = mondayDay,
            snapshotReader = reader,
            remindersEnabled = { true },
            showNotification = { slot, _, _ ->
                if (slot.id == "slot-a") {
                    throw RuntimeException("Simulated notification failure")
                }
                notified.add(slot.id)
            },
            rescheduleNextAlarm = {
                rescheduleCalled++
            },
        )

        assertEquals(listOf("slot-b"), notified)
        assertEquals(1, rescheduleCalled)
        assertTrue(rescheduleCalled == 1)
    }

    @Test
    fun classEndAlarmReceiver_syncsWidgetEvenWhenRemindersDisabled() = runTest {
        database.semesterDao().upsert(semester.toEntity())
        database.subjectDao().upsert(Subject("sub-a", semester.id, "Math", colorArgb = 0xFF111215).toEntity())
        database.timetableSlotDao().upsert(
            TimetableSlot("slot-a", "sub-a", ComponentType.LECTURE, 1, monday.dayOfWeek.value, 540, 600, effectiveFromEpochDay = mondayDay).toEntity(),
        )

        var widgetSyncCalled = 0
        var rescheduleCalled = 0
        var notificationCalled = 0

        ClassEndAlarmReceiver.handleAlarmGroup(
            slotIds = listOf("slot-a"),
            dateEpochDay = mondayDay,
            snapshotReader = reader,
            remindersEnabled = { false },
            showNotification = { _, _, _ -> notificationCalled++ },
            syncWidget = { widgetSyncCalled++ },
            rescheduleNextAlarm = { rescheduleCalled++ },
        )

        assertEquals(0, notificationCalled)
        assertEquals(1, widgetSyncCalled)
        assertEquals(1, rescheduleCalled)
    }
}
