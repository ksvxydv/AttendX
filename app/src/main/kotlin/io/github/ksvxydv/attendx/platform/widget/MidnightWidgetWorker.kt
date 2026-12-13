package io.github.ksvxydv.attendx.platform.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.ksvxydv.attendx.platform.alarm.AlarmScheduler
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Daily midnight worker that refreshes [AttendanceWidget] for the new calendar date and ensures
 * the next class-end alarm is armed.
 */
class MidnightWidgetWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WorkerEntryPoint {
        fun alarmScheduler(): AlarmScheduler
    }

    override suspend fun doWork(): Result {
        val entryPoint = EntryPointAccessors.fromApplication(
            applicationContext,
            WorkerEntryPoint::class.java,
        )
        AttendanceWidget().updateAll(applicationContext)
        entryPoint.alarmScheduler().scheduleNextAlarm()
        return Result.success()
    }

    companion object {
        const val WORK_NAME = "attendx_midnight_widget_refresh"

        fun enqueuePeriodic(
            context: Context,
            replaceExisting: Boolean = false,
            zoneId: ZoneId = ZoneId.systemDefault(),
        ) {
            val delayMinutes = millisUntilNextMidnight(zoneId = zoneId) / 60_000L
            val request = PeriodicWorkRequestBuilder<MidnightWidgetWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(delayMinutes.coerceAtLeast(1L), TimeUnit.MINUTES)
                .build()

            val policy = if (replaceExisting) {
                ExistingPeriodicWorkPolicy.UPDATE
            } else {
                ExistingPeriodicWorkPolicy.KEEP
            }
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, policy, request)
        }

        internal fun millisUntilNextMidnight(
            now: ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault()),
            zoneId: ZoneId = now.zone,
        ): Long {
            val zonedNow = now.withZoneSameInstant(zoneId)
            val nextMidnight = LocalDate.from(zonedNow).plusDays(1).atStartOfDay(zoneId)
            return Duration.between(zonedNow, nextMidnight).toMillis().coerceAtLeast(60_000L)
        }
    }
}
