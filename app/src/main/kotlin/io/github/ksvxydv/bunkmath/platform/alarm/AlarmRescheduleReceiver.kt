package io.github.ksvxydv.bunkmath.platform.alarm

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.platform.widget.MidnightWidgetWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Re-arms the single next class-end alarm, updates the Glance widget, and refreshes the midnight
 * worker after boot, time/timezone changes, app updates, or exact-alarm permission changes.
 */
class AlarmRescheduleReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ReceiverEntryPoint {
        fun alarmScheduler(): AlarmScheduler
        fun widgetSyncTrigger(): WidgetSyncTrigger
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in ALLOWED_ACTIONS) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val entryPoint = EntryPointAccessors.fromApplication(appContext, ReceiverEntryPoint::class.java)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        scope.launch {
            try {
                runRescheduleSteps(
                    scheduleNextAlarm = { entryPoint.alarmScheduler().scheduleNextAlarm() },
                    syncWidget = { entryPoint.widgetSyncTrigger().onAttendanceMutated() },
                    scheduleMidnightWidget = { MidnightWidgetWorker.scheduleNext(appContext) },
                    ensureAlarmWatchdog = {
                        AlarmWatchdogWorker.enqueuePeriodic(appContext, replaceExisting = false)
                    },
                )
            } finally {
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    companion object {
        private const val TAG = "AlarmRescheduleRcvr"

        internal suspend fun runRescheduleSteps(
            scheduleNextAlarm: suspend () -> Unit,
            syncWidget: suspend () -> Unit,
            scheduleMidnightWidget: () -> Unit,
            ensureAlarmWatchdog: () -> Unit,
            onFinish: () -> Unit = {},
        ) {
            try {
                runIsolatedStep("scheduleNextAlarm") { scheduleNextAlarm() }
                runIsolatedStep("widgetSyncTrigger") { syncWidget() }
                runIsolatedStep("scheduleMidnightWidget") { scheduleMidnightWidget() }
                runIsolatedStep("ensureAlarmWatchdog") { ensureAlarmWatchdog() }
            } finally {
                onFinish()
            }
        }

        private inline fun runIsolatedStep(stepName: String, block: () -> Unit) {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w(TAG, "Reschedule step failed: $stepName", e)
            }
        }

        private val ALLOWED_ACTIONS: Set<String> = buildSet {
            add(Intent.ACTION_BOOT_COMPLETED)
            add(Intent.ACTION_TIME_CHANGED)
            add(Intent.ACTION_TIMEZONE_CHANGED)
            add(Intent.ACTION_MY_PACKAGE_REPLACED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)
            }
        }
    }
}
