package io.github.ksvxydv.bunkmath

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import dagger.hilt.android.HiltAndroidApp
import io.github.ksvxydv.bunkmath.data.ai.AndroidMediaPreprocessor
import io.github.ksvxydv.bunkmath.data.repository.SystemTodayClock
import io.github.ksvxydv.bunkmath.data.scan.session.ScanSessionStore
import io.github.ksvxydv.bunkmath.platform.alarm.AlarmScheduler
import io.github.ksvxydv.bunkmath.platform.alarm.AlarmWatchdogWorker
import io.github.ksvxydv.bunkmath.platform.notification.NotificationHelper
import io.github.ksvxydv.bunkmath.platform.report.MonochromeReportRenderer
import io.github.ksvxydv.bunkmath.platform.widget.MidnightWidgetWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Application entry point for Hilt DI, alarm re-arming, and midnight widget scheduling. */
@HiltAndroidApp
class BunkMathApplication : Application() {

    @Inject
    lateinit var alarmScheduler: AlarmScheduler

    @Inject
    lateinit var notificationHelper: NotificationHelper

    @Inject
    lateinit var todayClock: SystemTodayClock

    @Inject
    lateinit var scanSessionStore: ScanSessionStore

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        todayClock.start()
        notificationHelper.ensureChannel()
        MidnightWidgetWorker.scheduleNext(this, replaceExisting = false)
        AlarmWatchdogWorker.enqueuePeriodic(this)
        appScope.launch {
            alarmScheduler.scheduleNextAlarm()
            runCatching {
                scanSessionStore.cleanupStale(ScanSessionStore.STALE_SESSION_MAX_AGE_MS)
                AndroidMediaPreprocessor.cleanupStaleTempCaptures(
                    context = this@BunkMathApplication,
                    maxAgeMs = AndroidMediaPreprocessor.STALE_CAPTURE_MAX_AGE_MS,
                )
                MonochromeReportRenderer.cleanupCachedReports(this@BunkMathApplication)
            }
        }
    }
}
