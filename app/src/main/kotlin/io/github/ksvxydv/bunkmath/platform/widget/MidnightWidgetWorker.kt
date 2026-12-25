package io.github.ksvxydv.bunkmath.platform.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.ksvxydv.bunkmath.domain.MidnightDelayCalculator
import io.github.ksvxydv.bunkmath.platform.alarm.AlarmScheduler
import kotlinx.coroutines.CancellationException
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Self-rescheduling one-time midnight worker that refreshes [AttendanceWidget] for the new
 * calendar date and ensures the next class-end alarm is armed.
 *
 * Defaults to [ExistingWorkPolicy.REPLACE] under a v2 unique work name (used on time/timezone
 * changes and inside [doWork]), while app startup passes `replaceExisting = false` (`KEEP`) so
 * waking a dead process for a due midnight job never overwrites it with tomorrow's schedule.
 * Cancels the legacy periodic work name so upgraded installs never leave duplicate or stale jobs.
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
        var shouldReschedule = true
        return try {
            val entryPoint = EntryPointAccessors.fromApplication(
                applicationContext,
                WorkerEntryPoint::class.java,
            )
            AttendanceWidget.refreshAll(applicationContext)
            entryPoint.alarmScheduler().scheduleNextAlarm()
            Result.success()
        } catch (ce: CancellationException) {
            shouldReschedule = false
            throw ce
        } finally {
            if (shouldReschedule && !isStopped) {
                scheduleNext(applicationContext)
            }
        }
    }

    companion object {
        const val LEGACY_WORK_NAME = "bunkmath_midnight_widget_refresh"
        const val WORK_NAME = "bunkmath_midnight_widget_refresh_v2"

        fun scheduleNext(
            context: Context,
            zoneId: ZoneId = ZoneId.systemDefault(),
            now: ZonedDateTime = ZonedDateTime.now(zoneId),
            replaceExisting: Boolean = true,
        ) {
            val workManager = WorkManager.getInstance(context)
            workManager.cancelUniqueWork(LEGACY_WORK_NAME)

            val delay = MidnightDelayCalculator.delayUntilNextMidnight(now = now, zone = zoneId)
            val request = OneTimeWorkRequestBuilder<MidnightWidgetWorker>()
                .setInitialDelay(delay.toMillis(), TimeUnit.MILLISECONDS)
                .build()

            val policy = if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            workManager.enqueueUniqueWork(WORK_NAME, policy, request)
        }

        internal fun millisUntilNextMidnight(
            now: ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault()),
            zoneId: ZoneId = now.zone,
        ): Long = MidnightDelayCalculator.delayUntilNextMidnight(now = now, zone = zoneId).toMillis()
    }
}
