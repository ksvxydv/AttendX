package io.github.ksvxydv.bunkmath.platform.notification

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.NotificationMarkResult
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * In-memory Room regression tests for [AttendanceRepository.markFromNotification] covering
 * missing slot, missing subject, mismatched slot/subject, stale intents after data replacement,
 * and idempotent repeat marks.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotificationActionTargetTest {

    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private var widgetCalls = 0
    private var alarmCalls = 0

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        database = Room.inMemoryDatabaseBuilder(context, BunkMathDatabase::class.java)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .allowMainThreadQueries()
            .build()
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
                override fun nowMillis(): Long = 1_700_000_000_000L
            },
        )
        widgetCalls = 0
        alarmCalls = 0
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun seedSemesterSubjectSlot(
        semId: String = "sem-1",
        subjId: String = "subj-1",
        slotId: String = "slot-1",
    ) {
        repository.upsertSemester(
            Semester(
                id = semId,
                name = "Autumn 2026",
                startDateEpochDay = 20700L,
                endDateEpochDay = 20900L,
                defaultTargetPercent = 75,
                excusedPolicy = ExcusedPolicy.EXCLUDE,
                isActive = true,
                updatedAt = 1L,
            ),
        )
        repository.upsertSubject(
            Subject(
                id = subjId,
                semesterId = semId,
                name = "Algorithms",
                code = "CS201",
                colorArgb = 0xFF2E7D32L,
                updatedAt = 1L,
            ),
        )
        repository.upsertSlot(
            TimetableSlot(
                id = slotId,
                subjectId = subjId,
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = 1,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                effectiveFromEpochDay = 20700L,
                updatedAt = 1L,
            ),
        )
    }

    @Test
    fun missingSlot_returnsStaleTargetWithoutWritingOrCrashing() = runTest {
        seedSemesterSubjectSlot()

        val result = repository.markFromNotification(
            subjectId = "subj-1",
            componentType = ComponentType.LECTURE,
            slotId = "bogus-slot",
            dateEpochDay = 20807L,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 1,
        )

        assertTrue(result is NotificationMarkResult.StaleTarget)
        assertTrue(repository.getRecordsByDate(20807L).isEmpty())
    }

    @Test
    fun missingSubject_returnsStaleTargetWithoutWritingOrCrashing() = runTest {
        seedSemesterSubjectSlot()

        val result = repository.markFromNotification(
            subjectId = "bogus-subject",
            componentType = ComponentType.LECTURE,
            slotId = "slot-1",
            dateEpochDay = 20807L,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 1,
        )

        assertTrue(result is NotificationMarkResult.StaleTarget)
        assertTrue(repository.getRecordsByDate(20807L).isEmpty())
    }

    @Test
    fun staleIntentAfterDataReplacement_returnsStaleTargetAndLeavesNewDataUntouched() = runTest {
        seedSemesterSubjectSlot(semId = "sem-old", subjId = "subj-old", slotId = "slot-old")

        // Simulate atomic backup restore replacing all tables
        database.attendanceRecordDao().deleteAll()
        database.timetableSlotDao().deleteAll()
        database.subjectDao().deleteAllBaselines()
        database.holidayDao().deleteAll()
        database.subjectDao().deleteAll()
        database.semesterDao().deleteAll()
        seedSemesterSubjectSlot(semId = "sem-new", subjId = "subj-new", slotId = "slot-new")

        val staleResult = repository.markFromNotification(
            subjectId = "subj-old",
            componentType = ComponentType.LECTURE,
            slotId = "slot-old",
            dateEpochDay = 20807L,
            status = AttendanceStatus.ABSENT,
            unitsSnapshot = 1,
        )

        assertTrue(staleResult is NotificationMarkResult.StaleTarget)
        assertTrue(repository.getRecordsByDate(20807L).isEmpty())
        assertEquals(1, repository.getSubjects("sem-new").size)
        assertEquals(1, repository.getActiveSlots("sem-new").size)
    }

    @Test
    fun mismatchedSlotAndSubject_returnsStaleTargetWithoutWriting() = runTest {
        seedSemesterSubjectSlot(semId = "sem-1", subjId = "subj-1", slotId = "slot-1")
        repository.upsertSubject(
            Subject(
                id = "subj-2",
                semesterId = "sem-1",
                name = "Signals",
                code = "EC202",
                colorArgb = 0xFF1565C0L,
                updatedAt = 1L,
            ),
        )

        val result = repository.markFromNotification(
            subjectId = "subj-2",
            componentType = ComponentType.LECTURE,
            slotId = "slot-1",
            dateEpochDay = 20807L,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 1,
        )

        assertTrue(result is NotificationMarkResult.StaleTarget)
        assertTrue(repository.getRecordsByDate(20807L).isEmpty())
    }

    @Test
    fun validTarget_marksOnceAndReturnsAlreadyMarkedOnDuplicate() = runTest {
        seedSemesterSubjectSlot()

        val first = repository.markFromNotification(
            subjectId = "subj-1",
            componentType = ComponentType.LECTURE,
            slotId = "slot-1",
            dateEpochDay = 20807L,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 1,
        )
        assertTrue(first is NotificationMarkResult.Marked)
        assertEquals(AttendanceStatus.PRESENT, (first as NotificationMarkResult.Marked).record.status)

        val second = repository.markFromNotification(
            subjectId = "subj-1",
            componentType = ComponentType.LECTURE,
            slotId = "slot-1",
            dateEpochDay = 20807L,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 1,
        )
        assertTrue(second is NotificationMarkResult.AlreadyMarked)
        assertEquals(1, repository.getRecordsByDate(20807L).size)
    }

    @Test
    fun handleMarkAction_onSaveFailure_keepsNotificationAndRepostsRetry() = runTest {
        var cancelledIds = mutableListOf<Int>()
        var retriedIds = mutableListOf<Int>()
        var rescheduleCalls = 0

        val handled = NotificationActionReceiver.handleMarkAction(
            notificationId = 42,
            markAction = { throw IllegalStateException("Disk full") },
            cancelNotification = { cancelledIds.add(it) },
            repostRetryNotification = { retriedIds.add(it) },
            rescheduleNextAlarm = { rescheduleCalls++ },
        )

        assertEquals(false, handled)
        assertTrue("Must NOT cancel notification on save failure", cancelledIds.isEmpty())
        assertEquals(listOf(42), retriedIds)
        assertEquals(1, rescheduleCalls)
    }
}
