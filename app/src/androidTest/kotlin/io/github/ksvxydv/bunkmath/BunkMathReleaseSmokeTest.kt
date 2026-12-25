package io.github.ksvxydv.bunkmath

import android.Manifest
import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.EntryPointAccessors
import io.github.ksvxydv.bunkmath.data.backup.BunkMathBackupCodec
import io.github.ksvxydv.bunkmath.data.backup.BunkMathBackupPayload
import io.github.ksvxydv.bunkmath.data.backup.BackupAttendanceRecord
import io.github.ksvxydv.bunkmath.data.backup.BackupHoliday
import io.github.ksvxydv.bunkmath.data.backup.BackupPreferences
import io.github.ksvxydv.bunkmath.data.backup.BackupSemester
import io.github.ksvxydv.bunkmath.data.backup.BackupSubject
import io.github.ksvxydv.bunkmath.data.backup.BackupSubjectBaseline
import io.github.ksvxydv.bunkmath.data.backup.BackupTimetableSlot
import io.github.ksvxydv.bunkmath.platform.widget.AttendanceWidget
import io.github.ksvxydv.bunkmath.platform.widget.AttendanceWidgetReceiver
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId

/**
 * Instrumented smoke tests designed to run against both debug and R8-minified release builds
 * (`-Pbunkmath.testBuildType=release`).
 */
@RunWith(AndroidJUnit4::class)
class BunkMathReleaseSmokeTest {

    @Test
    fun coldStart_initializesHiltGraphAndDarkModeShell() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertTrue(app is BunkMathApplication)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
            val foundRoot = waitForAnyNode(timeoutMs = 10_000L) { node ->
                node.matchesTextOrDesc("Welcome to BunkMath") || node.matchesTextOrDesc("Today")
            }
            assertNotNull("Expected BunkMath onboarding or Today shell on cold start", foundRoot)
        }
    }

    @Test
    fun backupCodec_roundTripsFullPayloadUnderR8Minification() {
        val payload = BunkMathBackupPayload(
            schemaVersion = 1,
            exportedAtMillis = 1_700_000_000_000L,
            semesters = listOf(
                BackupSemester(
                    id = "sem-r8",
                    name = "Fall 2026",
                    startDateEpochDay = 20_600L,
                    endDateEpochDay = 20_720L,
                    defaultTargetPercent = 75,
                    excusedPolicy = "EXCLUDE",
                    isActive = true,
                    updatedAt = 1_000L,
                ),
            ),
            subjects = listOf(
                BackupSubject(
                    id = "sub-r8",
                    semesterId = "sem-r8",
                    name = "Operating Systems",
                    code = "CS301",
                    colorArgb = 0xFF00506E,
                    targetPercentOverride = 80,
                    instructorName = "Dr. Rao",
                    meetingUrl = "https://meet.example.com/cs301",
                    isArchived = false,
                    updatedAt = 1_100L,
                ),
            ),
            baselines = listOf(
                BackupSubjectBaseline(
                    subjectId = "sub-r8",
                    componentType = "LECTURE",
                    attendedUnits = 4,
                    totalUnits = 5,
                    updatedAt = 1_200L,
                ),
            ),
            timetableSlots = listOf(
                BackupTimetableSlot(
                    id = "slot-r8",
                    subjectId = "sub-r8",
                    componentType = "LAB",
                    units = 2,
                    dayOfWeek = 1,
                    startTimeMinutes = 540,
                    endTimeMinutes = 660,
                    roomNumber = "Lab-1",
                    effectiveFromEpochDay = 20_600L,
                    updatedAt = 1_300L,
                ),
            ),
            attendanceRecords = listOf(
                BackupAttendanceRecord(
                    id = "rec-r8",
                    subjectId = "sub-r8",
                    componentType = "LAB",
                    slotId = "slot-r8",
                    dateEpochDay = 20_605L,
                    status = "PRESENT",
                    unitsSnapshot = 2,
                    note = "Lab 1",
                    updatedAt = 1_400L,
                ),
            ),
            holidays = listOf(
                BackupHoliday(
                    id = "hol-r8",
                    semesterId = "sem-r8",
                    startDateEpochDay = 20_620L,
                    endDateEpochDay = 20_621L,
                    label = "Break",
                    updatedAt = 1_500L,
                ),
            ),
            preferences = BackupPreferences(
                remindersEnabled = false,
                exactAlarmEnabled = true,
                themeMode = "DARK",
                favoriteSubjectIds = listOf("sub-r8"),
                defaultLabUnits = 2,
            ),
        )

        val encoded = BunkMathBackupCodec.encode(payload)
        assertTrue(encoded.contains("\"defaultLabUnits\": 2"))

        val decoded = BunkMathBackupCodec.decodeAndValidate(encoded)
        assertEquals(1, decoded.semesters.size)
        assertEquals(1, decoded.subjects.size)
        assertEquals(1, decoded.baselines.size)
        assertEquals(1, decoded.timetableSlots.size)
        assertEquals(1, decoded.attendanceRecords.size)
        assertEquals(1, decoded.holidays.size)
        assertEquals(2, decoded.preferences?.defaultLabUnits)
        assertEquals(listOf("sub-r8"), decoded.preferences?.favoriteSubjectIds)
    }

    @Test
    fun glanceWidget_resolvesEntryPointSnapshotAndProvider() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val receiverInfo = context.packageManager.getReceiverInfo(
            ComponentName(context, AttendanceWidgetReceiver::class.java),
            PackageManager.GET_META_DATA,
        )
        assertNotNull(receiverInfo)
        assertNotNull(AttendanceWidget())

        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            AttendanceWidget.WidgetEntryPoint::class.java,
        )
        val snapshot = entryPoint.snapshotLoader().load(ZoneId.systemDefault())
        assertTrue(snapshot.semesterName.isNotBlank())
        assertTrue(snapshot.percentageText.isNotBlank())
    }

    @Test
    fun subjectEditor_preservesInProgressInputAcrossRecreate() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitForAnyNode(timeoutMs = 10_000L) { node ->
                node.matchesTextOrDesc("Welcome to BunkMath") || node.matchesTextOrDesc("Today")
            }

            if (findNode { it.matchesTextOrDesc("Welcome to BunkMath") } != null) {
                val semesterField = waitForAnyNode(timeoutMs = 5_000L) { it.isEditable }
                    ?: error("Expected editable Semester Name field")
                setNodeText(semesterField, "Smoke Semester")

                val startButton = waitForNodeScrollingIfNeeded(timeoutMs = 5_000L) {
                    it.matchesTextOrDesc("Start Semester")
                } ?: error("Expected Start Semester button")
                clickNode(startButton)
            }

            val subjectsTab = waitForAnyNode(timeoutMs = 10_000L) {
                it.matchesTextOrDesc("Subjects")
            } ?: error("Expected Subjects navigation tab")
            clickNode(subjectsTab)

            val addSubjectBtn = waitForAnyNode(timeoutMs = 10_000L) {
                it.matchesTextOrDesc("Add Subject")
            } ?: error("Expected Add Subject FAB")
            clickNode(addSubjectBtn)

            val subjectNameField = waitForAnyNode(timeoutMs = 10_000L) {
                it.isEditable && it.hasDescendantOrSelf("Subject Name *")
            } ?: waitForAnyNode(timeoutMs = 2_000L) { it.isEditable }
                ?: error("Expected Subject Name field")
            setNodeText(subjectNameField, "Distributed Systems")

            val beforeRecreate = waitForAnyNode(timeoutMs = 5_000L) {
                it.matchesTextOrDesc("Distributed Systems")
            }
            assertNotNull(beforeRecreate)

            scenario.recreate()
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()

            val afterRecreate = waitForAnyNode(timeoutMs = 10_000L) {
                it.matchesTextOrDesc("Distributed Systems")
            }
            assertNotNull(
                "Expected in-progress subject name to survive Activity recreate()",
                afterRecreate,
            )
        }
    }

    private fun waitForAnyNode(
        timeoutMs: Long,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            findNode(predicate)?.let { return it }
            SystemClock.sleep(150L)
        }
        return null
    }

    private fun waitForNodeScrollingIfNeeded(
        timeoutMs: Long,
        predicate: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            findNode(predicate)?.takeIf { it.isVisibleToUser }?.let { return it }
            findNode { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            SystemClock.sleep(200L)
        }
        return findNode(predicate)
    }

    private fun findNode(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val uiAutomation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val root = uiAutomation.rootInActiveWindow ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (predicate(current)) {
                return current
            }
            for (i in 0 until current.childCount) {
                current.getChild(i)?.let { queue.addLast(it) }
            }
        }
        return null
    }

    private fun clickNode(node: AccessibilityNodeInfo) {
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) {
            target = target.parent
        }
        (target ?: node).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun setNodeText(node: AccessibilityNodeInfo, value: String) {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun AccessibilityNodeInfo.matchesTextOrDesc(expected: String): Boolean {
        val textMatch = text?.toString()?.equals(expected, ignoreCase = false) == true
        val descMatch = contentDescription?.toString()?.equals(expected, ignoreCase = false) == true
        return textMatch || descMatch
    }

    private fun AccessibilityNodeInfo.hasDescendantOrSelf(expected: String): Boolean {
        if (matchesTextOrDesc(expected)) return true
        for (i in 0 until childCount) {
            val child = getChild(i) ?: continue
            if (child.hasDescendantOrSelf(expected)) return true
        }
        return false
    }
}
