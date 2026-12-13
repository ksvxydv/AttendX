package io.github.ksvxydv.attendx

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import io.github.ksvxydv.attendx.platform.alarm.AlarmScheduler
import io.github.ksvxydv.attendx.platform.notification.NotificationHelper
import io.github.ksvxydv.attendx.platform.widget.MidnightWidgetWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Application entry point for Hilt DI, alarm re-arming, and midnight widget scheduling. */
@HiltAndroidApp
class AttendXApplication : Application() {

    @Inject
    lateinit var alarmScheduler: AlarmScheduler

    @Inject
    lateinit var notificationHelper: NotificationHelper

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        notificationHelper.ensureChannel()
        MidnightWidgetWorker.enqueuePeriodic(this)
        appScope.launch {
            alarmScheduler.scheduleNextAlarm()
        }
    }
}
