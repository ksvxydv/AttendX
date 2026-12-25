package io.github.ksvxydv.bunkmath.platform.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ksvxydv.bunkmath.data.preferences.SettingsPreferences
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.AttendanceSnapshotReader
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.platform.notification.NotificationHelper
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** Details of the currently scheduled class-end alarm for UI inspection. */
data class ScheduledAlarmInfo(
    val subjectName: String,
    val triggerAtMillis: Long,
    val isExact: Boolean,
)

/**
 * Schedules ONLY the single next upcoming class-end alarm via [AlarmManager].
 *
 * Uses `setExactAndAllowWhileIdle` when permitted and enabled, and automatically falls back to
 * `setAndAllowWhileIdle` otherwise (never declaring `USE_EXACT_ALARM`).
 */
@Singleton
class AlarmScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val snapshotReader: AttendanceSnapshotReader,
    private val settingsPreferences: SettingsPreferences,
    private val clock: EpochClock,
) : AlarmSyncTrigger {

    private val scheduleMutex = Mutex()
    private val notificationHelper by lazy { NotificationHelper(context) }

    private val alarmManager: AlarmManager?
        get() = context.getSystemService(AlarmManager::class.java)

    override suspend fun rescheduleNextAlarm() {
        scheduleNextAlarm()
    }

    /** Recomputes and arms the single next upcoming class-end alarm, cancelling any stale one. */
    suspend fun scheduleNextAlarm(): ScheduledAlarmInfo? = scheduleNextAlarm(
        postRecoveredNotification = { slot, subject, dateEpochDay ->
            notificationHelper.showClassEndNotification(
                slot = slot,
                subject = subject,
                dateEpochDay = dateEpochDay,
            )
        },
    )

    internal suspend fun scheduleNextAlarm(
        postRecoveredNotification: (TimetableSlot, Subject, Long) -> Boolean,
    ): ScheduledAlarmInfo? = scheduleMutex.withLock {
        val manager = alarmManager ?: return@withLock null
        cancelPendingAlarm(manager)

        val prefs = settingsPreferences.getReminderPreferences()
        if (!prefs.remindersEnabled) return@withLock null

        val nowMillis = clock.nowMillis()
        val zoneId = ZoneId.systemDefault()
        recoverMissedGraceWindowNotifications(
            nowMillis = nowMillis,
            zoneId = zoneId,
            postRecoveredNotification = postRecoveredNotification,
        )

        val next = computeNextAlarm(nowMillis = nowMillis, zoneId = zoneId) ?: return@withLock null
        val slotIds = ArrayList(next.occurrences.map { it.slot.id })
        val intent = buildAlarmIntent(
            slotId = next.occurrence.slot.id,
            slotIds = slotIds,
            subjectId = next.occurrence.slot.subjectId,
            dateEpochDay = next.occurrence.epochDay,
        )
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val useExact = prefs.exactAlarmEnabled && canScheduleExactAlarms(manager)
        var scheduledExact = false
        if (useExact) {
            scheduledExact = try {
                manager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    next.triggerAtMillis,
                    pendingIntent,
                )
                true
            } catch (_: SecurityException) {
                manager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    next.triggerAtMillis,
                    pendingIntent,
                )
                false
            }
        } else {
            manager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                next.triggerAtMillis,
                pendingIntent,
            )
        }

        val subjectName = snapshotReader.getSubjectById(next.occurrence.slot.subjectId)?.name ?: "Class"
        ScheduledAlarmInfo(
            subjectName = subjectName,
            triggerAtMillis = next.triggerAtMillis,
            isExact = scheduledExact,
        )
    }

    /** Computes the next class-end alarm summary without modifying the system alarm state. */
    suspend fun peekNextAlarm(): ScheduledAlarmInfo? {
        val prefs = settingsPreferences.getReminderPreferences()
        if (!prefs.remindersEnabled) return null
        val next = computeNextAlarm() ?: return null
        val subjectName = snapshotReader.getSubjectById(next.occurrence.slot.subjectId)?.name ?: "Class"
        return ScheduledAlarmInfo(
            subjectName = subjectName,
            triggerAtMillis = next.triggerAtMillis,
            isExact = prefs.exactAlarmEnabled && canScheduleExactAlarms(),
        )
    }

    fun canScheduleExactAlarms(): Boolean {
        val manager = alarmManager ?: return false
        return canScheduleExactAlarms(manager)
    }

    private fun canScheduleExactAlarms(manager: AlarmManager): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            manager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    private suspend fun recoverMissedGraceWindowNotifications(
        nowMillis: Long,
        zoneId: ZoneId,
        postRecoveredNotification: (TimetableSlot, Subject, Long) -> Boolean,
    ) {
        val semester = snapshotReader.getActiveSemester() ?: return
        val slots = snapshotReader.getActiveSlots(semester.id)
        if (slots.isEmpty()) return
        val holidays = snapshotReader.getHolidays(semester.id)
        val records = snapshotReader.getRecordsBySemester(semester.id)
        val todayEpochDay = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate().toEpochDay()

        val missed = NextClassEndFinder.findRecentlyEndedUnmarked(
            semester = semester,
            slots = slots,
            holidays = holidays,
            records = records,
            nowMillis = nowMillis,
            zoneId = zoneId,
        )
        for (occurrence in missed) {
            if (wasAlreadyNotified(context, occurrence.slot.id, occurrence.epochDay)) continue
            val subject = snapshotReader.getSubjectById(occurrence.slot.subjectId) ?: continue
            if (subject.isArchived || subject.semesterId != semester.id) continue
            val posted = runCatching {
                postRecoveredNotification(occurrence.slot, subject, occurrence.epochDay)
            }.getOrDefault(false)
            if (posted) {
                markNotified(context, occurrence.slot.id, occurrence.epochDay, todayEpochDay)
            }
        }
    }

    private suspend fun computeNextAlarm(
        nowMillis: Long = clock.nowMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): UpcomingClassAlarm? {
        val semester = snapshotReader.getActiveSemester() ?: return null
        val slots = snapshotReader.getActiveSlots(semester.id)
        if (slots.isEmpty()) return null
        val holidays = snapshotReader.getHolidays(semester.id)
        val records = snapshotReader.getRecordsBySemester(semester.id)
        return NextClassEndFinder.findNext(
            semester = semester,
            slots = slots,
            holidays = holidays,
            records = records,
            nowMillis = nowMillis,
            zoneId = zoneId,
        )
    }

    private fun cancelPendingAlarm(manager: AlarmManager) {
        val existing = PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            Intent(context, ClassEndAlarmReceiver::class.java).apply {
                action = ACTION_CLASS_END_ALARM
            },
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (existing != null) {
            manager.cancel(existing)
            existing.cancel()
        }
    }

    private fun buildAlarmIntent(
        slotId: String,
        slotIds: ArrayList<String>,
        subjectId: String,
        dateEpochDay: Long,
    ): Intent = Intent(context, ClassEndAlarmReceiver::class.java).apply {
        action = ACTION_CLASS_END_ALARM
        putExtra(EXTRA_SLOT_ID, slotId)
        putStringArrayListExtra(EXTRA_SLOT_IDS, slotIds)
        putExtra(EXTRA_SUBJECT_ID, subjectId)
        putExtra(EXTRA_DATE_EPOCH_DAY, dateEpochDay)
    }

    companion object {
        const val ACTION_CLASS_END_ALARM = "io.github.ksvxydv.bunkmath.action.CLASS_END_ALARM"
        const val EXTRA_SLOT_ID = "extra_slot_id"
        const val EXTRA_SLOT_IDS = "extra_slot_ids"
        const val EXTRA_SUBJECT_ID = "extra_subject_id"
        const val EXTRA_DATE_EPOCH_DAY = "extra_date_epoch_day"
        private const val ALARM_REQUEST_CODE = 41001
        private const val PREFS_NOTIFIED = "bunkmath_alarm_notified"
        private const val KEY_NOTIFIED_KEYS = "notified_slot_days"
        private const val RETENTION_DAYS = 2L

        private fun notifiedKey(slotId: String, dateEpochDay: Long): String = "$dateEpochDay|$slotId"

        fun wasAlreadyNotified(context: Context, slotId: String, dateEpochDay: Long): Boolean {
            val prefs = context.getSharedPreferences(PREFS_NOTIFIED, Context.MODE_PRIVATE)
            val set = prefs.getStringSet(KEY_NOTIFIED_KEYS, null) ?: return false
            return notifiedKey(slotId, dateEpochDay) in set
        }

        fun markNotified(
            context: Context,
            slotId: String,
            dateEpochDay: Long,
            todayEpochDay: Long = dateEpochDay,
        ) {
            val prefs = context.getSharedPreferences(PREFS_NOTIFIED, Context.MODE_PRIVATE)
            val minKeepDay = todayEpochDay - RETENTION_DAYS
            val updated = HashSet<String>()
            prefs.getStringSet(KEY_NOTIFIED_KEYS, null)?.forEach { entry ->
                val day = entry.substringBefore('|').toLongOrNull()
                if (day != null && day >= minKeepDay) {
                    updated.add(entry)
                }
            }
            updated.add(notifiedKey(slotId, dateEpochDay))
            prefs.edit().putStringSet(KEY_NOTIFIED_KEYS, updated).apply()
        }
    }
}
