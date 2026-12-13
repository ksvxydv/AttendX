package io.github.ksvxydv.attendx.platform.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ksvxydv.attendx.data.repository.WidgetSyncTrigger
import javax.inject.Inject
import javax.inject.Singleton

/** Production [WidgetSyncTrigger] refreshing all Glance [AttendanceWidget] instances. */
@Singleton
class GlanceWidgetSyncTrigger @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : WidgetSyncTrigger {
    override suspend fun onAttendanceMutated() {
        AttendanceWidget().updateAll(context)
    }
}
