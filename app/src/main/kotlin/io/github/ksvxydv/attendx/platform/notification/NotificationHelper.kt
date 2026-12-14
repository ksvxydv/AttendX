package io.github.ksvxydv.attendx.platform.notification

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
import io.github.ksvxydv.attendx.MainActivity
import io.github.ksvxydv.attendx.R
import io.github.ksvxydv.attendx.domain.model.AttendanceStatus
import io.github.ksvxydv.attendx.domain.model.ComponentType
import io.github.ksvxydv.attendx.domain.model.Subject
import io.github.ksvxydv.attendx.domain.model.TimetableSlot
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds and posts class-end notifications with inline `Present` / `Absent` / `Cancelled`
 * actions and an optional direct `Join Meeting` (`ACTION_VIEW`) activity PendingIntent.
 */
@Singleton
class NotificationHelper @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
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

        val contentIntent = PendingIntent.getActivity(
            context,
            notificationId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val componentLabel = when (slot.componentType) {
            ComponentType.LECTURE -> "Lecture"
            ComponentType.TUTORIAL -> "Tutorial"
            ComponentType.LAB -> "Practical"
        }
        val timeRange = "${formatTime(slot.startTimeMinutes)} – ${formatTime(slot.endTimeMinutes)}"
        val roomSuffix = slot.roomNumber?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
        val bodyText = "$componentLabel ($timeRange$roomSuffix). Mark your attendance."

        val builder = NotificationCompat.Builder(context, CHANNEL_CLASS_END)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${subject.name} ended")
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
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

        parseMeetingUri(subject.meetingUrl)?.let { meetingUri ->
            val joinIntent = Intent(Intent.ACTION_VIEW, meetingUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val joinPendingIntent = PendingIntent.getActivity(
                context,
                requestCodeFor(slot.id, dateEpochDay, JOIN_ACTION_OFFSET),
                joinIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, "Join Meeting", joinPendingIntent)
        }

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
        const val CHANNEL_CLASS_END = "attendx_class_end"
        const val ACTION_MARK_ATTENDANCE = "io.github.ksvxydv.attendx.action.MARK_ATTENDANCE"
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

        fun parseMeetingUri(rawUrl: String?): Uri? {
            val trimmed = rawUrl?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val normalized = when {
                trimmed.startsWith("http://", ignoreCase = true) ||
                    trimmed.startsWith("https://", ignoreCase = true) -> trimmed
                !trimmed.contains("://") && trimmed.contains(".") -> "https://$trimmed"
                else -> return null
            }
            val parsed = Uri.parse(normalized)
            val scheme = parsed.scheme?.lowercase(Locale.US)
            return if ((scheme == "http" || scheme == "https") && !parsed.host.isNullOrBlank()) {
                parsed
            } else {
                null
            }
        }

        private fun formatTime(minutesFromMidnight: Int): String {
            val safe = minutesFromMidnight.coerceIn(0, 1440)
            val hour24 = (safe / 60) % 24
            val minute = safe % 60
            val suffix = if (hour24 < 12) "AM" else "PM"
            val hour12 = when (hour24 % 12) {
                0 -> 12
                else -> hour24 % 12
            }
            return String.format(Locale.US, "%d:%02d %s", hour12, minute, suffix)
        }
    }
}
