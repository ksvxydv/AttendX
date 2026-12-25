package io.github.ksvxydv.bunkmath.platform.widget

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class MidnightWidgetWorkerTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val config = Configuration.Builder()
            .setMinimumLoggingLevel(Log.DEBUG)
            .setExecutor(SynchronousExecutor())
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
    }

    @Test
    fun millisUntilNextMidnight_atLastSecondOfDay_isOneSecond() {
        val zone = ZoneId.of("UTC")
        val now = ZonedDateTime.of(2026, 12, 20, 23, 59, 59, 0, zone)
        assertEquals(1_000L, MidnightWidgetWorker.millisUntilNextMidnight(now = now, zoneId = zone))
    }

    @Test
    fun scheduleNext_usesV2UniqueOneTimeWorkCancelsLegacyAndReplacesOnReschedule() {
        val workManager = WorkManager.getInstance(context)
        val zone = ZoneId.of("Asia/Kolkata")

        val legacyRequest = PeriodicWorkRequestBuilder<MidnightWidgetWorker>(1, TimeUnit.DAYS).build()
        workManager.enqueueUniquePeriodicWork(
            MidnightWidgetWorker.LEGACY_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            legacyRequest,
        ).result.get()

        MidnightWidgetWorker.scheduleNext(
            context = context,
            zoneId = zone,
            now = ZonedDateTime.of(2026, 12, 20, 20, 0, 0, 0, zone),
        )

        val legacyInfos = workManager.getWorkInfosForUniqueWork(MidnightWidgetWorker.LEGACY_WORK_NAME).get()
        assertTrue(
            "Expected legacy periodic work to be cancelled, got: ${legacyInfos.map { it.state }}",
            legacyInfos.all { it.state == WorkInfo.State.CANCELLED },
        )

        val firstInfos = workManager.getWorkInfosForUniqueWork(MidnightWidgetWorker.WORK_NAME).get()
        assertEquals("Expected exactly 1 v2 midnight job", 1, firstInfos.size)
        val firstJob = firstInfos.single()
        assertEquals(WorkInfo.State.ENQUEUED, firstJob.state)
        assertEquals("Expected one-time work", null, firstJob.periodicityInfo)
        assertEquals(4 * 3_600_000L, firstJob.initialDelayMillis)

        // Simulate clock jump forward (+75d) then back to 22:00 today.
        MidnightWidgetWorker.scheduleNext(
            context = context,
            zoneId = zone,
            now = ZonedDateTime.of(2027, 3, 5, 22, 0, 0, 0, zone),
        )
        MidnightWidgetWorker.scheduleNext(
            context = context,
            zoneId = zone,
            now = ZonedDateTime.of(2026, 12, 20, 22, 0, 0, 0, zone),
        )

        val replacedInfos = workManager.getWorkInfosForUniqueWork(MidnightWidgetWorker.WORK_NAME).get()
        val enqueued = replacedInfos.filter { it.state == WorkInfo.State.ENQUEUED }
        assertEquals("Expected exactly 1 enqueued v2 job after REPLACE", 1, enqueued.size)
        assertNotEquals("Expected REPLACE to enqueue a fresh work ID", firstJob.id, enqueued.single().id)
        assertEquals(2 * 3_600_000L, enqueued.single().initialDelayMillis)
    }

    @Test
    fun scheduleNext_withKeep_preservesAlreadyQueuedWork() {
        val workManager = WorkManager.getInstance(context)
        val zone = ZoneId.of("Asia/Kolkata")

        // First schedule at 23:55 (5 min delay — simulates a nearly-due midnight job).
        MidnightWidgetWorker.scheduleNext(
            context = context,
            zoneId = zone,
            now = ZonedDateTime.of(2026, 12, 20, 23, 55, 0, 0, zone),
            replaceExisting = true,
        )
        val originalJob = workManager.getWorkInfosForUniqueWork(MidnightWidgetWorker.WORK_NAME)
            .get()
            .single { it.state == WorkInfo.State.ENQUEUED }

        // App startup calls with replaceExisting = false (KEEP) at 00:00:01 the next day.
        MidnightWidgetWorker.scheduleNext(
            context = context,
            zoneId = zone,
            now = ZonedDateTime.of(2026, 12, 21, 0, 0, 1, 0, zone),
            replaceExisting = false,
        )

        val afterStartupInfos = workManager.getWorkInfosForUniqueWork(MidnightWidgetWorker.WORK_NAME)
            .get()
            .filter { it.state == WorkInfo.State.ENQUEUED }
        assertEquals("Expected exactly 1 enqueued job", 1, afterStartupInfos.size)
        assertEquals("KEEP must preserve existing work ID", originalJob.id, afterStartupInfos.single().id)
        assertEquals(
            "KEEP must preserve existing delay",
            originalJob.initialDelayMillis,
            afterStartupInfos.single().initialDelayMillis,
        )
    }
}
