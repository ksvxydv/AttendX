package io.github.ksvxydv.attendx.platform.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.ksvxydv.attendx.data.preferences.SettingsPreferences
import io.github.ksvxydv.attendx.data.repository.AttendanceSnapshotReader
import io.github.ksvxydv.attendx.domain.TimetableExpander
import io.github.ksvxydv.attendx.platform.notification.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Non-exported receiver fired when a scheduled class ends.
 *
 * Posts a reminder notification if reminders are enabled and the class is still unmarked, then
 * immediately chains the single next upcoming class-end alarm.
 */
class ClassEndAlarmReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ReceiverEntryPoint {
        fun snapshotReader(): AttendanceSnapshotReader
        fun settingsPreferences(): SettingsPreferences
        fun notificationHelper(): NotificationHelper
        fun alarmScheduler(): AlarmScheduler
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != AlarmScheduler.ACTION_CLASS_END_ALARM) return

        val slotId = intent.getStringExtra(AlarmScheduler.EXTRA_SLOT_ID) ?: return
        val dateEpochDay = intent.getLongExtra(AlarmScheduler.EXTRA_DATE_EPOCH_DAY, Long.MIN_VALUE)
        if (dateEpochDay == Long.MIN_VALUE) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val entryPoint = EntryPointAccessors.fromApplication(appContext, ReceiverEntryPoint::class.java)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        scope.launch {
            try {
                val prefs = entryPoint.settingsPreferences().getReminderPreferences()
                if (prefs.remindersEnabled) {
                    val snapshotReader = entryPoint.snapshotReader()
                    val semester = snapshotReader.getActiveSemester()
                    val slot = snapshotReader.getSlotById(slotId)
                    val subject = slot?.let { snapshotReader.getSubjectById(it.subjectId) }

                    val slotActiveOnDate = slot != null &&
                        slot.effectiveFromEpochDay <= dateEpochDay &&
                        (slot.effectiveToEpochDay == null || dateEpochDay <= slot.effectiveToEpochDay)

                    val isHoliday = semester != null &&
                        TimetableExpander.isHoliday(dateEpochDay, snapshotReader.getHolidays(semester.id))

                    val alreadyMarked = snapshotReader.getRecordBySlotAndDate(slotId, dateEpochDay) != null

                    if (semester != null &&
                        slot != null &&
                        subject != null &&
                        !subject.isArchived &&
                        subject.semesterId == semester.id &&
                        slotActiveOnDate &&
                        !isHoliday &&
                        !alreadyMarked
                    ) {
                        entryPoint.notificationHelper().showClassEndNotification(
                            slot = slot,
                            subject = subject,
                            dateEpochDay = dateEpochDay,
                        )
                    }
                }
                entryPoint.alarmScheduler().scheduleNextAlarm()
            } finally {
                pendingResult.finish()
                scope.cancel()
            }
        }
    }
}
