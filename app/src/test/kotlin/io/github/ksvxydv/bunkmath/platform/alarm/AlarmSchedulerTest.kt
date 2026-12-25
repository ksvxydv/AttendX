package io.github.ksvxydv.bunkmath.platform.alarm

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.mapper.toEntity
import io.github.ksvxydv.bunkmath.data.preferences.SettingsPreferences
import io.github.ksvxydv.bunkmath.data.repository.AttendanceSnapshotReader
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class AlarmSchedulerTest {

    private lateinit var context: Context
    private lateinit var database: BunkMathDatabase
    private lateinit var preferences: SettingsPreferences
    private lateinit var shadowAlarmManager: ShadowAlarmManager
    private lateinit var scheduler: AlarmScheduler
    private var fakeNowMillis: Long = 0L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, BunkMathDatabase::class.java)
            .allowMainThreadQueries()
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
        preferences = SettingsPreferences(context)
        val alarmManager = context.getSystemService(AlarmManager::class.java)!!
        shadowAlarmManager = Shadows.shadowOf(alarmManager)

        val today = LocalDate.of(2026, 9, 7)
        val zone = ZoneId.systemDefault()
        fakeNowMillis = today.atTime(8, 0).atZone(zone).toInstant().toEpochMilli()

        val reader = AttendanceSnapshotReader(
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
        )
        scheduler = AlarmScheduler(
            context = context,
            snapshotReader = reader,
            settingsPreferences = preferences,
            clock = object : EpochClock {
                override fun nowMillis(): Long = fakeNowMillis
            },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun seedTwoClassesToday() {
        val today = LocalDate.of(2026, 9, 7)
        val day = today.toEpochDay()
        database.semesterDao().upsert(
            Semester(
                id = "sem-1",
                name = "Fall 2026",
                startDateEpochDay = day,
                endDateEpochDay = day + 30L,
            ).toEntity(),
        )
        database.subjectDao().upsert(
            Subject(
                id = "sub-1",
                semesterId = "sem-1",
                name = "Algorithms",
                colorArgb = 0xFF1E88E5,
            ).toEntity(),
        )
        database.timetableSlotDao().upsert(
            TimetableSlot(
                id = "slot-1",
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = today.dayOfWeek.value,
                startTimeMinutes = 9 * 60,
                endTimeMinutes = 10 * 60,
                effectiveFromEpochDay = day,
            ).toEntity(),
        )
        database.timetableSlotDao().upsert(
            TimetableSlot(
                id = "slot-2",
                subjectId = "sub-1",
                componentType = ComponentType.LAB,
                units = 2,
                dayOfWeek = today.dayOfWeek.value,
                startTimeMinutes = 11 * 60,
                endTimeMinutes = 13 * 60,
                effectiveFromEpochDay = day,
            ).toEntity(),
        )
    }

    @Test
    fun scheduleNextAlarm_chainsSingleExactAlarmWhenPermittedAndFallsBackWhenNot() = runTest {
        seedTwoClassesToday()
        preferences.setRemindersEnabled(true)
        preferences.setExactAlarmEnabled(true)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)

        val exactInfo = scheduler.scheduleNextAlarm()
        assertNotNull(exactInfo)
        assertTrue(exactInfo!!.isExact)
        assertEquals("Algorithms", exactInfo.subjectName)
        assertEquals(1, shadowAlarmManager.scheduledAlarms.size)

        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        val fallbackInfo = scheduler.scheduleNextAlarm()
        assertNotNull(fallbackInfo)
        assertFalse(fallbackInfo!!.isExact)
        assertEquals(1, shadowAlarmManager.scheduledAlarms.size)
    }

    @Test
    fun scheduleNextAlarm_cancelsExistingAlarmWhenRemindersDisabled() = runTest {
        seedTwoClassesToday()
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        scheduler.scheduleNextAlarm()
        assertEquals(1, shadowAlarmManager.scheduledAlarms.size)

        preferences.setRemindersEnabled(false)
        val afterDisable = scheduler.scheduleNextAlarm()
        assertNull(afterDisable)
        assertEquals(0, shadowAlarmManager.scheduledAlarms.size)
    }

    @Test
    fun scheduleNextAlarm_afterDelayedAlarm_postsMissedReminderOnceWithinGraceWindow() = runTest {
        seedTwoClassesToday()
        preferences.setRemindersEnabled(true)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)

        val today = LocalDate.of(2026, 9, 7)
        val zone = ZoneId.systemDefault()
        // Class 1 ended at 10:00; reschedule runs at 10:12 (inside 30-min grace window).
        fakeNowMillis = today.atTime(10, 12).atZone(zone).toInstant().toEpochMilli()

        val recovered = mutableListOf<String>()
        val next = scheduler.scheduleNextAlarm(
            postRecoveredNotification = { slot, _, _ ->
                recovered.add(slot.id)
                true
            },
        )

        assertNotNull(next)
        assertEquals(listOf("slot-1"), recovered)
        assertEquals(today.atTime(13, 0).atZone(zone).toInstant().toEpochMilli(), next!!.triggerAtMillis)

        // Second reschedule inside grace window must NOT re-post slot-1.
        val recoveredAgain = mutableListOf<String>()
        scheduler.scheduleNextAlarm(
            postRecoveredNotification = { slot, _, _ ->
                recoveredAgain.add(slot.id)
                true
            },
        )
        assertTrue("Already-notified slot must not repost", recoveredAgain.isEmpty())
    }
}
