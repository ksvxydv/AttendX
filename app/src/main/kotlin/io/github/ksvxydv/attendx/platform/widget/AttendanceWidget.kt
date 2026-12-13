package io.github.ksvxydv.attendx.platform.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.ksvxydv.attendx.MainActivity

/**
 * Jetpack Glance home-screen widget displaying overall attendance percentage and today's
 * remaining classes directly from Room.
 */
class AttendanceWidget : GlanceAppWidget() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WidgetEntryPoint {
        fun snapshotLoader(): WidgetSnapshotLoader
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            WidgetEntryPoint::class.java,
        )
        val snapshot = entryPoint.snapshotLoader().load()

        provideContent {
            GlanceTheme {
                AttendanceWidgetContent(snapshot = snapshot)
            }
        }
    }
}

@Composable
private fun AttendanceWidgetContent(snapshot: WidgetSnapshot) {
    val colors = GlanceTheme.colors
    val badgeBg = if (snapshot.isOnTrack) colors.primaryContainer else colors.errorContainer
    val badgeFg = if (snapshot.isOnTrack) colors.onPrimaryContainer else colors.onErrorContainer

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(colors.surface)
            .cornerRadius(20.dp)
            .clickable(actionStartActivity<MainActivity>())
            .padding(14.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = snapshot.semesterName,
                    style = TextStyle(
                        color = colors.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Text(
                    text = snapshot.standingText,
                    style = TextStyle(
                        color = colors.onSurfaceVariant,
                        fontSize = 11.sp,
                    ),
                    maxLines = 1,
                )
            }

            Spacer(modifier = GlanceModifier.width(8.dp))

            Box(
                modifier = GlanceModifier
                    .background(badgeBg)
                    .cornerRadius(12.dp)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = snapshot.percentageText,
                    style = TextStyle(
                        color = badgeFg,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(10.dp))

        if (!snapshot.hasActiveSemester) {
            Text(
                text = "Tap to create your first semester",
                style = TextStyle(color = colors.onSurfaceVariant, fontSize = 12.sp),
                maxLines = 2,
            )
            return@Column
        }

        val headerText = when {
            snapshot.isTodayHoliday -> "Holiday: ${snapshot.holidayLabel ?: "No classes today"}"
            snapshot.remainingCount == 0 -> "No remaining classes today"
            snapshot.remainingCount == 1 -> "1 remaining class today"
            else -> "${snapshot.remainingCount} remaining classes today"
        }

        Text(
            text = headerText,
            style = TextStyle(
                color = colors.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            ),
            maxLines = 1,
        )

        if (snapshot.remainingClasses.isNotEmpty()) {
            Spacer(modifier = GlanceModifier.height(6.dp))
            snapshot.remainingClasses.forEach { item ->
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${item.subjectName} (${item.componentLabel})",
                        style = TextStyle(
                            color = colors.onSurface,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight(),
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    Text(
                        text = item.timeRange,
                        style = TextStyle(
                            color = colors.onSurfaceVariant,
                            fontSize = 11.sp,
                        ),
                        maxLines = 1,
                    )
                }
            }
            if (snapshot.remainingCount > snapshot.remainingClasses.size) {
                val extra = snapshot.remainingCount - snapshot.remainingClasses.size
                Text(
                    text = "+$extra more",
                    style = TextStyle(
                        color = colors.onSurfaceVariant,
                        fontSize = 11.sp,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}
