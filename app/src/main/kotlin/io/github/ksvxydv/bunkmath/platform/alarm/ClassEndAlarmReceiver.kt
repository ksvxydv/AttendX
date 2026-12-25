package io.github.ksvxydv.bunkmath.platform.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.ksvxydv.bunkmath.data.preferences.SettingsPreferences
import io.github.ksvxydv.bunkmath.data.repository.AttendanceSnapshotReader
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.TimetableExpander
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.platform.notification.NotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Non-exported receiver fired when one or more scheduled classes end at the same minute.
 *
 * Uses `goAsync()` with a structured coroutine scope, isolates failures per occurrence so one
 * notification error never aborts sibling classes, and always re-arms the next alarm inside
 * `finally` before calling `pendingResult.finish()`.
 */
class ClassEndAlarmReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ReceiverEntryPoint {
        fun snapshotReader(): AttendanceSnapshotReader
        fun settingsPreferences(): SettingsPreferences
        fun notificationHelper(): NotificationHelper
        fun widgetSyncTrigger(): WidgetSyncTrigger
        fun alarmScheduler(): AlarmScheduler
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != AlarmScheduler.ACTION_CLASS_END_ALARM) return

        val slotIds = intent.getStringArrayListExtra(AlarmScheduler.EXTRA_SLOT_IDS)
            ?.filter { it.isNotBlank() }
            ?.distinct()
            ?.takeIf { it.isNotEmpty() }
            ?: listOfNotNull(intent.getStringExtra(AlarmScheduler.EXTRA_SLOT_ID)?.takeIf { it.isNotBlank() })
        if (slotIds.isEmpty()) return

        val dateEpochDay = intent.getLongExtra(AlarmScheduler.EXTRA_DATE_EPOCH_DAY, Long.MIN_VALUE)
        if (dateEpochDay == Long.MIN_VALUE) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val entryPoint = EntryPointAccessors.fromApplication(appContext, ReceiverEntryPoint::class.java)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        scope.launch {
            try {
                handleAlarmGroup(
                    slotIds = slotIds,
                    dateEpochDay = dateEpochDay,
                    snapshotReader = entryPoint.snapshotReader(),
                    remindersEnabled = { entryPoint.settingsPreferences().getReminderPreferences().remindersEnabled },
                    showNotification = { slot, subject, epochDay ->
                        val posted = entryPoint.notificationHelper().showClassEndNotification(
                            slot = slot,
                            subject = subject,
                            dateEpochDay = epochDay,
                        )
                        if (posted) {
                            AlarmScheduler.markNotified(appContext, slot.id, epochDay, epochDay)
                        }
                    },
                    syncWidget = {
                        entryPoint.widgetSyncTrigger().onAttendanceMutated()
                    },
                    rescheduleNextAlarm = {
                        entryPoint.alarmScheduler().scheduleNextAlarm()
                    },
                )
            } finally {
                pendingResult.finish()
                scope.cancel()
            }
        }
    }

    companion object {
        internal suspend fun handleAlarmGroup(
            slotIds: List<String>,
            dateEpochDay: Long,
            snapshotReader: AttendanceSnapshotReader,
            remindersEnabled: suspend () -> Boolean,
            showNotification: (slot: TimetableSlot, subject: Subject, dateEpochDay: Long) -> Unit,
            syncWidget: suspend () -> Unit = {},
            rescheduleNextAlarm: suspend () -> Unit,
        ) {
            try {
                if (remindersEnabled()) {
                    val semester = snapshotReader.getActiveSemester()
                    val isHoliday = semester != null &&
                        TimetableExpander.isHoliday(dateEpochDay, snapshotReader.getHolidays(semester.id))

                    if (semester != null && !isHoliday) {
                        for (slotId in slotIds) {
                            try {
                                val slot = snapshotReader.getSlotById(slotId) ?: continue
                                val subject = snapshotReader.getSubjectById(slot.subjectId) ?: continue

                                val effectiveTo = slot.effectiveToEpochDay
                                val slotActiveOnDate =
                                    slot.effectiveFromEpochDay <= dateEpochDay &&
                                        (effectiveTo == null || dateEpochDay <= effectiveTo)
                                val alreadyMarked =
                                    snapshotReader.getRecordBySlotAndDate(slotId, dateEpochDay) != null

                                if (!subject.isArchived &&
                                    subject.semesterId == semester.id &&
                                    slotActiveOnDate &&
                                    !alreadyMarked
                                ) {
                                    showNotification(slot, subject, dateEpochDay)
                                }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (_: Exception) {
                                // Isolate failure per occurrence so remaining sibling alarms still fire.
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                // Swallow top-level lookup/preference errors so next alarm is still re-armed in finally.
            } finally {
                try {
                    syncWidget()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    // Widget sync failure must never prevent re-arming the next alarm.
                }
                rescheduleNextAlarm()
            }
        }
    }
}
