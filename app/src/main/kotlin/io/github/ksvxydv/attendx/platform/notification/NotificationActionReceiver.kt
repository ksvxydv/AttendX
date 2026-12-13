package io.github.ksvxydv.attendx.platform.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.ksvxydv.attendx.data.repository.AttendanceRepository
import io.github.ksvxydv.attendx.domain.model.AttendanceStatus
import io.github.ksvxydv.attendx.domain.model.ComponentType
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
                entryPoint.attendanceRepository().mark(
                    subjectId = subjectId,
                    componentType = componentType,
                    slotId = slotId,
                    dateEpochDay = dateEpochDay,
                    status = status,
                    unitsSnapshot = units,
                )
                if (notificationId != 0) {
                    NotificationManagerCompat.from(appContext).cancel(notificationId)
                }
            } finally {
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    companion object {
        private val ALLOWED_NOTIFICATION_STATUSES = setOf(
            AttendanceStatus.PRESENT,
            AttendanceStatus.ABSENT,
            AttendanceStatus.CANCELLED,
        )
    }
}
