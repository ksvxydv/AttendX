package io.github.ksvxydv.bunkmath.platform.widget

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.mapper.toEntity
import io.github.ksvxydv.bunkmath.data.preferences.ThemeMode
import io.github.ksvxydv.bunkmath.data.repository.AttendanceSnapshotReader
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.domain.PercentFormatter
import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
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
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class WidgetSnapshotLoaderTest {

    private lateinit var database: BunkMathDatabase
    private lateinit var loader: WidgetSnapshotLoader
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 9, 7)

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            BunkMathDatabase::class.java,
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

        // Baseline: 3/4 + Record: 1/1 = 4/5 = 80% (unified PercentFormatter format)
        val snapshot = loader.load(zoneId = zone)
        assertTrue(snapshot.hasActiveSemester)
        assertEquals("80%", snapshot.percentageText)
        assertEquals(4L, snapshot.attendedUnits)
        assertEquals(5L, snapshot.totalCountedUnits)
        assertEquals(75, snapshot.targetPercent)
        assertTrue(snapshot.isOnTrack)
        assertEquals("On track", snapshot.compactStandingText)
        assertEquals(1, snapshot.remainingCount)
        val remaining = snapshot.remainingClasses.single()
        assertEquals("Networks", remaining.subjectName)
        assertEquals("P", remaining.componentLabel)
        assertEquals("80%", remaining.subjectPercentText)
        assertTrue(remaining.isSubjectOnTrack)
    }

    @Test
    fun load_excludesArchivedSubjectsFromOverallPercentage() = runTest {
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
            Subject(id = "sub-active", semesterId = "sem-1", name = "Networks", colorArgb = 0xFF111215, isArchived = false).toEntity(),
        )
        database.subjectDao().upsert(
            Subject(id = "sub-arch", semesterId = "sem-1", name = "Archived", colorArgb = 0xFF3F4652, isArchived = true).toEntity(),
        )
        database.subjectDao().upsertBaseline(
            SubjectBaseline(subjectId = "sub-active", componentType = ComponentType.LECTURE, attendedUnits = 1, totalUnits = 2).toEntity(),
        )
        database.subjectDao().upsertBaseline(
            SubjectBaseline(subjectId = "sub-arch", componentType = ComponentType.LECTURE, attendedUnits = 20, totalUnits = 20).toEntity(),
        )

        val snapshot = loader.load(zoneId = zone)
        assertEquals("50%", snapshot.percentageText)
    }

    @Test
    fun load_noActiveSemester_matchesPercentFormatterEmptyPlaceholder() = runTest {
        val snapshot = loader.load(zoneId = zone)
        assertEquals(false, snapshot.hasActiveSemester)
        assertEquals(PercentFormatter.format(null), snapshot.percentageText)
    }

    @Test
    fun widgetFormatters_resolveThemeModeAgainstSystemDark() {
        assertEquals(true, WidgetFormatters.resolveIsDark(ThemeMode.DARK, systemIsDark = false))
        assertEquals(false, WidgetFormatters.resolveIsDark(ThemeMode.LIGHT, systemIsDark = true))
        assertEquals(true, WidgetFormatters.resolveIsDark(ThemeMode.SYSTEM, systemIsDark = true))
        assertEquals(false, WidgetFormatters.resolveIsDark(ThemeMode.SYSTEM, systemIsDark = false))
    }

    @Test
    fun widgetFormatters_formatBadgeHeadersAndFooterStates() {
        assertEquals("SEM IV", WidgetFormatters.formatSemesterBadge("  Sem IV "))
        assertEquals("BUNKMATH", WidgetFormatters.formatSemesterBadge("   "))
        assertEquals("9a–10:30a", WidgetFormatters.formatCompactTimeRange(9 * 60, 10 * 60 + 30))

        val base = WidgetSnapshot(
            hasActiveSemester = true,
            semesterName = "Sem IV",
            percentageText = "84%",
            standingText = "Safe · Can skip 4",
            isOnTrack = true,
            isTodayHoliday = false,
            holidayLabel = null,
            remainingCount = 0,
            remainingClasses = emptyList(),
            attendedUnits = 42,
            totalCountedUnits = 50,
            targetPercent = 75,
            compactStandingText = "Safe (+4)",
        )
        assertEquals("42 / 50 units", WidgetFormatters.footerHeadline(base))
        assertEquals("Target 75% · Safe (+4)", WidgetFormatters.footerSubtitle(base))
        assertEquals("TODAY · ALL CLEAR", WidgetFormatters.remainingHeaderText(base))

        val oneLeft = base.copy(remainingCount = 1)
        assertEquals("UP NEXT · 1 LEFT", WidgetFormatters.remainingHeaderText(oneLeft))
        val threeLeft = base.copy(remainingCount = 3)
        assertEquals("UP NEXT · 3 LEFT", WidgetFormatters.remainingHeaderText(threeLeft))

        val emptyClasses = base.copy(
            percentageText = "--%",
            attendedUnits = 0,
            totalCountedUnits = 0,
            compactStandingText = "No classes logged yet",
        )
        assertEquals("No classes logged yet", WidgetFormatters.footerHeadline(emptyClasses))
        assertEquals("Target 75% · Open Today to mark", WidgetFormatters.footerSubtitle(emptyClasses))

        val holiday = base.copy(isTodayHoliday = true, holidayLabel = "Diwali")
        assertEquals("HOLIDAY · Diwali", WidgetFormatters.remainingHeaderText(holiday))
        assertEquals("Holiday · Diwali", WidgetFormatters.footerSubtitle(holiday))

        val noSem = base.copy(hasActiveSemester = false)
        assertEquals("No active semester", WidgetFormatters.footerHeadline(noSem))
        assertEquals("Set up BunkMath to track attendance", WidgetFormatters.footerSubtitle(noSem))
    }

    @Test
    fun widgetLayoutSpec_scalesContentToFitSupportedHeights() {
        val compact = resolveWidgetLayoutSpec(90f)
        assertEquals(1, compact.maxVisibleClasses)
        assertEquals(false, compact.showSectionHeader)
        assertEquals(false, compact.showOverflowLine)
        assertEquals(false, compact.showFooterSubtitle)
        assertEquals(false, compact.showOpenTodayChip)

        val medium = resolveWidgetLayoutSpec(110f)
        assertEquals(2, medium.maxVisibleClasses)
        assertEquals(false, medium.showSectionHeader)
        assertEquals(false, medium.showOverflowLine)
        assertEquals(true, medium.showFooterSubtitle)
        assertEquals(false, medium.showOpenTodayChip)

        val expanded = resolveWidgetLayoutSpec(165f)
        assertEquals(3, expanded.maxVisibleClasses)
        assertEquals(true, expanded.showSectionHeader)
        assertEquals(false, expanded.showOverflowLine)
        assertEquals(true, expanded.showFooterSubtitle)
        assertEquals(true, expanded.showOpenTodayChip)

        val tall = resolveWidgetLayoutSpec(190f)
        assertEquals(3, tall.maxVisibleClasses)
        assertEquals(true, tall.showOverflowLine)
    }
}
