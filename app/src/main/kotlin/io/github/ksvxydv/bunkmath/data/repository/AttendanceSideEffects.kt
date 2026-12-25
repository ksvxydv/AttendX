package io.github.ksvxydv.bunkmath.data.repository

import javax.inject.Inject

/** Trigger invoked after attendance or schedule mutations to refresh home-screen widgets. */
interface WidgetSyncTrigger {
    suspend fun onAttendanceMutated()
}

/** Trigger invoked after attendance or schedule mutations to re-arm the next class-end alarm. */
interface AlarmSyncTrigger {
    suspend fun rescheduleNextAlarm()
}

/** Provides current epoch milliseconds for entity `updatedAt` timestamps. */
interface EpochClock {
    fun nowMillis(): Long
}

/** Default no-op widget sync trigger used until the Glance widget is wired. */
class NoOpWidgetSyncTrigger @Inject constructor() : WidgetSyncTrigger {
    override suspend fun onAttendanceMutated() = Unit
}

/** Default no-op alarm sync trigger used until AlarmScheduler is wired. */
class NoOpAlarmSyncTrigger @Inject constructor() : AlarmSyncTrigger {
    override suspend fun rescheduleNextAlarm() = Unit
}

/** Production wall-clock time provider. */
class SystemEpochClock @Inject constructor() : EpochClock {
    override fun nowMillis(): Long = System.currentTimeMillis()
}
