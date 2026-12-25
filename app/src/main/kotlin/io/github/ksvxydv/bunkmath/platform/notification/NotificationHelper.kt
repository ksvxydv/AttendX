package io.github.ksvxydv.bunkmath.platform.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ksvxydv.bunkmath.MainActivity
import io.github.ksvxydv.bunkmath.R
import io.github.ksvxydv.bunkmath.domain.MeetingUrlParser
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds and posts class-end notifications with strictly 3 inline actions (`Present` / `Absent` /
 * `Cancelled`). When a subject has a valid meeting URL, tapping the notification body launches it
 * directly via `ACTION_VIEW`; otherwise it falls back to [MainActivity].
 */
@Singleton
class NotificationHelper @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_CLASS_END) != null) return

        val channel = NotificationChannel(
            CHANNEL_CLASS_END,
            context.getString(R.string.notification_channel_class_end_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notification_channel_class_end_description)
        }
        manager.createNotificationChannel(channel)
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun areNotificationsAllowed(): Boolean =
        hasNotificationPermission() && NotificationManagerCompat.from(context).areNotificationsEnabled()

    @SuppressLint("MissingPermission")
    fun showClassEndNotification(
        slot: TimetableSlot,
        subject: Subject,
        dateEpochDay: Long,
    ): Boolean {
        if (!areNotificationsAllowed()) return false
        ensureChannel()

        val notificationId = notificationIdFor(slot.id, dateEpochDay)
        val notification = buildClassEndNotification(
            slot = slot,
            subject = subject,
            dateEpochDay = dateEpochDay,
            notificationId = notificationId,
        )
        NotificationManagerCompat.from(context).notify(notificationId, notification)
        return true
    }

    fun buildClassEndNotification(
        slot: TimetableSlot,
        subject: Subject,
        dateEpochDay: Long,
        notificationId: Int = notificationIdFor(slot.id, dateEpochDay),
    ): Notification {
        ensureChannel()

        val meetingUri = parseMeetingUri(subject.meetingUrl)
        val contentIntent = if (meetingUri != null) {
            val joinIntent = Intent(Intent.ACTION_VIEW, meetingUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            PendingIntent.getActivity(
                context,
                requestCodeFor(slot.id, dateEpochDay, JOIN_ACTION_OFFSET),
                joinIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            PendingIntent.getActivity(
                context,
                notificationId,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        val componentLabel = when (slot.componentType) {
            ComponentType.LECTURE -> "Lecture"
            ComponentType.TUTORIAL -> "Tutorial"
            ComponentType.LAB -> "Practical"
        }
        val timeRange = BunkMathFormatters.formatTimeRange(slot.startTimeMinutes, slot.endTimeMinutes)
        val roomSuffix = slot.roomNumber?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
        val bodyText = if (meetingUri != null) {
            "$componentLabel ($timeRange$roomSuffix). Tap to join meeting."
        } else {
            "$componentLabel ($timeRange$roomSuffix). Mark your attendance."
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_CLASS_END)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${subject.name} ended")
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .addAction(
                0,
                "Present",
                markActionPendingIntent(slot, dateEpochDay, AttendanceStatus.PRESENT, notificationId),
            )
            .addAction(
                0,
                "Absent",
                markActionPendingIntent(slot, dateEpochDay, AttendanceStatus.ABSENT, notificationId),
            )
            .addAction(
                0,
                "Cancelled",
                markActionPendingIntent(slot, dateEpochDay, AttendanceStatus.CANCELLED, notificationId),
            )

        return builder.build()
    }

    private fun markActionPendingIntent(
        slot: TimetableSlot,
        dateEpochDay: Long,
        status: AttendanceStatus,
        notificationId: Int,
    ): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_MARK_ATTENDANCE
            putExtra(EXTRA_SLOT_ID, slot.id)
            putExtra(EXTRA_SUBJECT_ID, slot.subjectId)
            putExtra(EXTRA_COMPONENT_TYPE, slot.componentType.name)
            putExtra(EXTRA_DATE_EPOCH_DAY, dateEpochDay)
            putExtra(EXTRA_UNITS, slot.units)
            putExtra(EXTRA_STATUS, status.name)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(slot.id, dateEpochDay, status.ordinal + 1),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL_CLASS_END = "bunkmath_class_end"
        const val ACTION_MARK_ATTENDANCE = "io.github.ksvxydv.bunkmath.action.MARK_ATTENDANCE"
        const val EXTRA_SLOT_ID = "extra_slot_id"
        const val EXTRA_SUBJECT_ID = "extra_subject_id"
        const val EXTRA_COMPONENT_TYPE = "extra_component_type"
        const val EXTRA_DATE_EPOCH_DAY = "extra_date_epoch_day"
        const val EXTRA_UNITS = "extra_units"
        const val EXTRA_STATUS = "extra_status"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        private const val JOIN_ACTION_OFFSET = 100

        fun notificationIdFor(slotId: String, dateEpochDay: Long): Int {
            val raw = (31 * slotId.hashCode()) + dateEpochDay.hashCode()
            return if (raw == 0) 1 else raw
        }

        private fun requestCodeFor(slotId: String, dateEpochDay: Long, salt: Int): Int =
            (31 * notificationIdFor(slotId, dateEpochDay)) + salt

        fun parseMeetingUri(rawUrl: String?): Uri? =
            MeetingUrlParser.parse(rawUrl)?.let(Uri::parse)
    }
}
