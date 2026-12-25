package io.github.ksvxydv.bunkmath.platform.alarm

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Intent
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import dagger.hilt.internal.GeneratedComponent
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.platform.widget.MidnightWidgetWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = AlarmRescheduleReceiverTest.FakeEntryPointApp::class, sdk = [35])
class AlarmRescheduleReceiverTest {

    class FakeEntryPointApp :
        Application(),
        AlarmRescheduleReceiver.ReceiverEntryPoint,
        GeneratedComponent {

        var failAlarmScheduler = false
        var failWidgetSync = false
        val widgetSyncCalls = AtomicInteger(0)

        override fun alarmScheduler(): AlarmScheduler {
            if (failAlarmScheduler) {
                throw RuntimeException("Simulated alarmScheduler failure")
            }
            error("Unexpected alarmScheduler call in test")
        }

        override fun widgetSyncTrigger(): WidgetSyncTrigger = object : WidgetSyncTrigger {
            override suspend fun onAttendanceMutated() {
                widgetSyncCalls.incrementAndGet()
                if (failWidgetSync) {
                    throw RuntimeException("Simulated widget sync failure")
                }
            }
        }
    }

    private lateinit var app: FakeEntryPointApp

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.failAlarmScheduler = true
        app.failWidgetSync = false
        app.widgetSyncCalls.set(0)

        val config = Configuration.Builder()
            .setMinimumLoggingLevel(Log.DEBUG)
            .setExecutor(SynchronousExecutor())
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(app, config)
    }

    @Test
    fun onReceive_whenFirstStepThrows_runsRemainingStepsAndFinishesPendingResult() {
        val receiver = AlarmRescheduleReceiver()
        val pendingResult = createPendingResult()
        val finishFuture = Shadows.shadowOf(pendingResult).future
        setPendingResult(receiver, pendingResult)

        val intent = Intent(Intent.ACTION_TIME_CHANGED)
        receiver.onReceive(app, intent)

        finishFuture.get(5L, TimeUnit.SECONDS)
        val workManager = WorkManager.getInstance(app)

        assertTrue(
            "Expected pendingResult.finish() to be called even when step 1 throws",
            finishFuture.isDone,
        )
        assertEquals(
            "Expected widgetSyncTrigger to run even after alarmScheduler threw",
            1,
            app.widgetSyncCalls.get(),
        )

        val midnightInfos = workManager.getWorkInfosForUniqueWork(MidnightWidgetWorker.WORK_NAME).get()
        assertEquals(
            "Expected MidnightWidgetWorker to be enqueued even after alarmScheduler threw",
            1,
            midnightInfos.count { it.state == WorkInfo.State.ENQUEUED },
        )

        val watchdogInfos = workManager.getWorkInfosForUniqueWork(AlarmWatchdogWorker.WORK_NAME).get()
        assertEquals(
            "Expected AlarmWatchdogWorker to be enqueued even after alarmScheduler threw",
            1,
            watchdogInfos.count { it.state == WorkInfo.State.ENQUEUED },
        )
    }

    @Test
    fun runRescheduleSteps_whenFirstStepThrows_executesRemainingStepsAndCallsOnFinish() = runTest {
        val executed = mutableListOf<String>()
        var finishCalled = false

        AlarmRescheduleReceiver.runRescheduleSteps(
            scheduleNextAlarm = { throw RuntimeException("Simulated alarmScheduler failure") },
            syncWidget = { executed.add("widgetSync") },
            scheduleMidnightWidget = { executed.add("midnightWidget") },
            ensureAlarmWatchdog = { executed.add("alarmWatchdog") },
            onFinish = { finishCalled = true },
        )

        assertEquals(listOf("widgetSync", "midnightWidget", "alarmWatchdog"), executed)
        assertTrue("Expected onFinish to run in finally", finishCalled)
    }

    @Test
    fun runRescheduleSteps_rethrowsCancellationExceptionAndCallsOnFinish() = runTest {
        var syncCalled = false
        var finishCalled = false
        var rethrown = false

        try {
            AlarmRescheduleReceiver.runRescheduleSteps(
                scheduleNextAlarm = { throw CancellationException("cancelled") },
                syncWidget = { syncCalled = true },
                scheduleMidnightWidget = {},
                ensureAlarmWatchdog = {},
                onFinish = { finishCalled = true },
            )
        } catch (_: CancellationException) {
            rethrown = true
        }

        assertTrue("Expected CancellationException to be rethrown", rethrown)
        assertTrue("Expected onFinish to run in finally", finishCalled)
        assertEquals("Expected subsequent step not to run after cancellation", false, syncCalled)
    }

    private fun setPendingResult(receiver: BroadcastReceiver, pendingResult: BroadcastReceiver.PendingResult) {
        val field = BroadcastReceiver::class.java.getDeclaredField("mPendingResult")
        field.isAccessible = true
        field.set(receiver, pendingResult)
    }

    private fun createPendingResult(): BroadcastReceiver.PendingResult {
        val ctor = BroadcastReceiver.PendingResult::class.java.declaredConstructors.first()
        ctor.isAccessible = true
        val args = Array<Any?>(ctor.parameterTypes.size) { index ->
            when (ctor.parameterTypes[index]) {
                Int::class.javaPrimitiveType -> if (index == 3) 2 else 0 // TYPE_UNREGISTERED
                Boolean::class.javaPrimitiveType -> false
                else -> null
            }
        }
        return ctor.newInstance(*args) as BroadcastReceiver.PendingResult
    }
}
