package io.github.ksvxydv.bunkmath.platform.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.ksvxydv.bunkmath.R
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.NotificationMarkResult
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Non-exported receiver handling inline `Present`, `Absent`, and `Cancelled` notification
 * actions via [goAsync] and the single write path [AttendanceRepository.mark].
 */
class NotificationActionReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ReceiverEntryPoint {
        fun attendanceRepository(): AttendanceRepository
        fun alarmSyncTrigger(): AlarmSyncTrigger
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != NotificationHelper.ACTION_MARK_ATTENDANCE) return

        val slotId = intent.getStringExtra(NotificationHelper.EXTRA_SLOT_ID) ?: return
        val subjectId = intent.getStringExtra(NotificationHelper.EXTRA_SUBJECT_ID) ?: return
        val componentTypeName = intent.getStringExtra(NotificationHelper.EXTRA_COMPONENT_TYPE) ?: return
        val statusName = intent.getStringExtra(NotificationHelper.EXTRA_STATUS) ?: return
        val dateEpochDay = intent.getLongExtra(NotificationHelper.EXTRA_DATE_EPOCH_DAY, Long.MIN_VALUE)
        val units = intent.getIntExtra(NotificationHelper.EXTRA_UNITS, 0)
        val notificationId = intent.getIntExtra(NotificationHelper.EXTRA_NOTIFICATION_ID, 0)

        if (dateEpochDay == Long.MIN_VALUE || units < 1) return
        val componentType = runCatching { ComponentType.valueOf(componentTypeName) }.getOrNull() ?: return
        val status = runCatching { AttendanceStatus.valueOf(statusName) }.getOrNull() ?: return
        if (status !in ALLOWED_NOTIFICATION_STATUSES) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val entryPoint = EntryPointAccessors.fromApplication(appContext, ReceiverEntryPoint::class.java)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        scope.launch {
            try {
                handleMarkAction(
                    notificationId = notificationId,
                    markAction = {
                        entryPoint.attendanceRepository().markFromNotification(
                            subjectId = subjectId,
                            componentType = componentType,
                            slotId = slotId,
                            dateEpochDay = dateEpochDay,
                            status = status,
                            unitsSnapshot = units,
                        )
                    },
                    cancelNotification = { id ->
                        NotificationManagerCompat.from(appContext).cancel(id)
                    },
                    repostRetryNotification = { id ->
                        repostSaveFailedNotification(appContext, intent, id)
                    },
                    rescheduleNextAlarm = {
                        entryPoint.alarmSyncTrigger().rescheduleNextAlarm()
                    },
                )
            } finally {
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun repostSaveFailedNotification(
        context: Context,
        originalIntent: Intent,
        notificationId: Int,
    ) {
        if (notificationId == 0) return
        val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission || !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager?.getNotificationChannel(NotificationHelper.CHANNEL_CLASS_END) == null) {
            return
        }
        val retryIntent = Intent(originalIntent).apply {
            setClass(context, NotificationActionReceiver::class.java)
        }
        val retryPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId,
            retryIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, NotificationHelper.CHANNEL_CLASS_END)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Attendance not saved")
            .setContentText("Couldn't save — tap to retry")
            .setContentIntent(retryPendingIntent)
            .setAutoCancel(false)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(notificationId, notification) }
    }

    companion object {
        private const val TAG = "NotificationActionRcvr"
        private val ALLOWED_NOTIFICATION_STATUSES = setOf(
            AttendanceStatus.PRESENT,
            AttendanceStatus.ABSENT,
            AttendanceStatus.CANCELLED,
        )

        internal suspend fun handleMarkAction(
            notificationId: Int,
            markAction: suspend () -> NotificationMarkResult,
            cancelNotification: (Int) -> Unit,
            repostRetryNotification: (Int) -> Unit,
            rescheduleNextAlarm: suspend () -> Unit,
        ): Boolean {
            var handled = false
            try {
                when (val result = markAction()) {
                    is NotificationMarkResult.Marked,
                    is NotificationMarkResult.AlreadyMarked,
                    -> {
                        handled = true
                    }
                    is NotificationMarkResult.StaleTarget -> {
                        Log.w(TAG, "Ignoring stale notification action: ${result.reason}")
                        handled = true
                    }
                }
                if (handled && notificationId != 0) {
                    runCatching { cancelNotification(notificationId) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to handle notification action for id=$notificationId", e)
                if (notificationId != 0) {
                    runCatching { repostRetryNotification(notificationId) }
                }
            } finally {
                runCatching { rescheduleNextAlarm() }
            }
            return handled
        }
    }
}
