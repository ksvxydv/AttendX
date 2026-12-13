package io.github.ksvxydv.attendx.platform.widget

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.attendx.data.local.AttendXDatabase
import io.github.ksvxydv.attendx.data.mapper.toEntity
import io.github.ksvxydv.attendx.data.repository.AttendanceSnapshotReader
import io.github.ksvxydv.attendx.data.repository.EpochClock
import io.github.ksvxydv.attendx.domain.model.AttendanceRecord
import io.github.ksvxydv.attendx.domain.model.AttendanceStatus
import io.github.ksvxydv.attendx.domain.model.ComponentType
import io.github.ksvxydv.attendx.domain.model.Semester
import io.github.ksvxydv.attendx.domain.model.Subject
import io.github.ksvxydv.attendx.domain.model.SubjectBaseline
import io.github.ksvxydv.attendx.domain.model.TimetableSlot
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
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
class WidgetSnapshotLoaderTest {

    private lateinit var database: AttendXDatabase
    private lateinit var loader: WidgetSnapshotLoader
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 9, 7)

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AttendXDatabase::class.java,
        )
            .allowMainThreadQueries()
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()

        val reader = AttendanceSnapshotReader(
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
        )
        val nowMillis = today.atTime(10, 30).atZone(zone).toInstant().toEpochMilli()
        loader = WidgetSnapshotLoader(
            snapshotReader = reader,
            clock = object : EpochClock {
                override fun nowMillis(): Long = nowMillis
            },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun load_computesOverallPercentageAndRemainingTodayClasses() = runTest {
        val day = today.toEpochDay()
        database.semesterDao().upsert(
            Semester(
                id = "sem-1",
                name = "Fall 2026",
                startDateEpochDay = day - 10L,
                endDateEpochDay = day + 60L,
                defaultTargetPercent = 75,
            ).toEntity(),
        )
        database.subjectDao().upsert(
            Subject(
                id = "sub-1",
                semesterId = "sem-1",
                name = "Networks",
                colorArgb = 0xFF1E88E5,
            ).toEntity(),
        )
        database.subjectDao().upsertBaseline(
            SubjectBaseline(
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                attendedUnits = 3,
                totalUnits = 4,
            ).toEntity(),
        )

        val slotMorning = TimetableSlot(
            id = "slot-morning",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = today.dayOfWeek.value,
            startTimeMinutes = 9 * 60,
            endTimeMinutes = 10 * 60,
            effectiveFromEpochDay = day - 10L,
        )
        val slotAlreadyMarked = TimetableSlot(
            id = "slot-marked",
            subjectId = "sub-1",
            componentType = ComponentType.TUTORIAL,
            units = 1,
            dayOfWeek = today.dayOfWeek.value,
            startTimeMinutes = 11 * 60,
            endTimeMinutes = 12 * 60,
            effectiveFromEpochDay = day - 10L,
        )
        val slotAfternoon = TimetableSlot(
            id = "slot-afternoon",
            subjectId = "sub-1",
            componentType = ComponentType.LAB,
            units = 2,
            dayOfWeek = today.dayOfWeek.value,
            startTimeMinutes = 14 * 60,
            endTimeMinutes = 16 * 60,
            effectiveFromEpochDay = day - 10L,
        )
        database.timetableSlotDao().upsert(slotMorning.toEntity())
        database.timetableSlotDao().upsert(slotAlreadyMarked.toEntity())
        database.timetableSlotDao().upsert(slotAfternoon.toEntity())

        database.attendanceRecordDao().upsert(
            AttendanceRecord(
                id = "rec-1",
                subjectId = "sub-1",
                componentType = ComponentType.TUTORIAL,
                slotId = slotAlreadyMarked.id,
                dateEpochDay = day,
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 1,
            ).toEntity(),
        )

        // Baseline: 3/4 + Record: 1/1 = 4/5 = 80.0%
        val snapshot = loader.load(zoneId = zone)
        assertTrue(snapshot.hasActiveSemester)
        assertEquals("80.0%", snapshot.percentageText)
        assertTrue(snapshot.isOnTrack)
        assertEquals(1, snapshot.remainingCount)
        assertEquals("Networks", snapshot.remainingClasses.single().subjectName)
        assertEquals("Lab", snapshot.remainingClasses.single().componentLabel)
    }
}
