package io.github.ksvxydv.bunkmath.platform.alarm

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

/**
 * Periodic watchdog worker that re-verifies and re-arms the next class-end alarm so OS restarts,
 * Doze kills, or revoked/restored permissions cannot leave reminders permanently dead.
 */
class AlarmWatchdogWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WorkerEntryPoint {
        fun alarmScheduler(): AlarmScheduler
    }

    override suspend fun doWork(): Result {
        return try {
            val entryPoint = EntryPointAccessors.fromApplication(
                applicationContext,
                WorkerEntryPoint::class.java,
            )
            entryPoint.alarmScheduler().scheduleNextAlarm()
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val WORK_NAME = "bunkmath_alarm_watchdog"

        fun enqueuePeriodic(
            context: Context,
            replaceExisting: Boolean = false,
        ) {
            val request = PeriodicWorkRequestBuilder<AlarmWatchdogWorker>(6, TimeUnit.HOURS).build()
            val policy = if (replaceExisting) {
                ExistingPeriodicWorkPolicy.UPDATE
            } else {
                ExistingPeriodicWorkPolicy.KEEP
            }
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, policy, request)
        }
    }
}
