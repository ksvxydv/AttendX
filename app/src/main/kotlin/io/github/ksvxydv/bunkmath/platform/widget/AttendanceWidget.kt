package io.github.ksvxydv.bunkmath.platform.widget

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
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
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.ksvxydv.bunkmath.MainActivity
import io.github.ksvxydv.bunkmath.R
import io.github.ksvxydv.bunkmath.data.preferences.SettingsPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

private data class WidgetPalette(
    val bgDrawable: Int,
    val surfaceDrawable: Int,
    val pillDrawable: Int,
    val alertPillDrawable: Int,
    val iconBtnDrawable: Int,
    val textPrimary: Color,
    val textSecondary: Color,
    val textAlert: Color,
    val badgeBgOnTrack: Int,
    val badgeFgOnTrack: Color,
    val badgeBgAlert: Int,
    val badgeFgAlert: Color,
)

private val ObsidianDarkWidgetPalette = WidgetPalette(
    bgDrawable = R.drawable.widget_bg_obsidian_dark,
    surfaceDrawable = R.drawable.widget_surface_dark,
    pillDrawable = R.drawable.widget_pill_dark,
    alertPillDrawable = R.drawable.widget_pill_alert_dark,
    iconBtnDrawable = R.drawable.widget_icon_btn_dark,
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFF9A9CA3),
    textAlert = Color(0xFFFF6B63),
    badgeBgOnTrack = R.drawable.widget_pill_dark,
    badgeFgOnTrack = Color(0xFFFFFFFF),
    badgeBgAlert = R.drawable.widget_pill_alert_dark,
    badgeFgAlert = Color(0xFFFF6B63),
)

private val MonochromeLightWidgetPalette = WidgetPalette(
    bgDrawable = R.drawable.widget_bg_obsidian_light,
    surfaceDrawable = R.drawable.widget_surface_light,
    pillDrawable = R.drawable.widget_pill_light,
    alertPillDrawable = R.drawable.widget_pill_alert_light,
    iconBtnDrawable = R.drawable.widget_icon_btn_light,
    textPrimary = Color(0xFF111114),
    textSecondary = Color(0xFF5F6368),
    textAlert = Color(0xFFC62828),
    badgeBgOnTrack = R.drawable.widget_pill_light,
    badgeFgOnTrack = Color(0xFF111114),
    badgeBgAlert = R.drawable.widget_pill_alert_light,
    badgeFgAlert = Color(0xFFC62828),
)

private val CompactWidgetSize = DpSize(140.dp, 90.dp)
private val MediumWidgetSize = DpSize(180.dp, 110.dp)
private val ExpandedWidgetSize = DpSize(240.dp, 165.dp)
private val TallWidgetSize = DpSize(240.dp, 185.dp)

internal data class WidgetLayoutSpec(
    val outerPadding: Dp,
    val headerButtonSize: Dp,
    val headerBottomGap: Dp,
    val maxVisibleClasses: Int,
    val showSectionHeader: Boolean,
    val showOverflowLine: Boolean,
    val rowVerticalPadding: Dp,
    val rowGap: Dp,
    val showFooterSubtitle: Boolean,
    val showOpenTodayChip: Boolean,
    val footerVerticalPadding: Dp,
    val footerHeadlineSizeSp: Int,
)

internal fun resolveWidgetLayoutSpec(heightDp: Float): WidgetLayoutSpec = when {
    heightDp < 110f -> WidgetLayoutSpec(
        outerPadding = 8.dp,
        headerButtonSize = 26.dp,
        headerBottomGap = 6.dp,
        maxVisibleClasses = 1,
        showSectionHeader = false,
        showOverflowLine = false,
        rowVerticalPadding = 5.dp,
        rowGap = 0.dp,
        showFooterSubtitle = false,
        showOpenTodayChip = false,
        footerVerticalPadding = 6.dp,
        footerHeadlineSizeSp = 12,
    )
    heightDp < 165f -> WidgetLayoutSpec(
        outerPadding = 10.dp,
        headerButtonSize = 26.dp,
        headerBottomGap = 6.dp,
        maxVisibleClasses = 2,
        showSectionHeader = false,
        showOverflowLine = false,
        rowVerticalPadding = 6.dp,
        rowGap = 4.dp,
        showFooterSubtitle = true,
        showOpenTodayChip = false,
        footerVerticalPadding = 7.dp,
        footerHeadlineSizeSp = 13,
    )
    else -> WidgetLayoutSpec(
        outerPadding = 14.dp,
        headerButtonSize = 28.dp,
        headerBottomGap = 10.dp,
        maxVisibleClasses = 3,
        showSectionHeader = true,
        showOverflowLine = heightDp >= 185f,
        rowVerticalPadding = 7.dp,
        rowGap = 5.dp,
        showFooterSubtitle = true,
        showOpenTodayChip = true,
        footerVerticalPadding = 10.dp,
        footerHeadlineSizeSp = 14,
    )
}

/** Immediate Glance refresh action invoked by the widget's compact refresh button. */
class RefreshAttendanceWidgetAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        AttendanceWidget.refreshAll(context)
    }
}

/**
 * Jetpack Glance home-screen widget styled in BunkMath's monochrome Obsidian Liquid Glass aesthetic
 * (no Material You wallpaper tinting), respecting the saved [ThemeMode].
 */
class AttendanceWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(CompactWidgetSize, MediumWidgetSize, ExpandedWidgetSize, TallWidgetSize),
    )

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WidgetEntryPoint {
        fun snapshotLoader(): WidgetSnapshotLoader
        fun settingsPreferences(): SettingsPreferences
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            WidgetEntryPoint::class.java,
        )
        // Capture refreshVersion before reading initial state so any concurrent update retriggers a reload.
        val initialRefreshVersion = refreshVersion.value
        val initialSnapshot = entryPoint.snapshotLoader().load()
        val initialPrefs = entryPoint.settingsPreferences().getReminderPreferences()

        provideContent {
            val currentRefreshVersion by refreshVersion.collectAsState()
            val reminderPrefs by entryPoint.settingsPreferences()
                .reminderPreferences
                .collectAsState(initial = initialPrefs)
            var snapshot by remember { mutableStateOf(initialSnapshot) }

            LaunchedEffect(currentRefreshVersion) {
                if (currentRefreshVersion != initialRefreshVersion) {
                    snapshot = entryPoint.snapshotLoader().load()
                }
            }

            val currentContext = LocalContext.current
            val systemIsDark = (currentContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val isDark = WidgetFormatters.resolveIsDark(
                themeMode = reminderPrefs.themeMode,
                systemIsDark = systemIsDark,
            )

            val size = LocalSize.current
            val layoutSpec = resolveWidgetLayoutSpec(size.height.value)

            AttendanceWidgetContent(
                snapshot = snapshot,
                palette = if (isDark) ObsidianDarkWidgetPalette else MonochromeLightWidgetPalette,
                layoutSpec = layoutSpec,
            )
        }
    }

    companion object {
        private val _refreshVersion = MutableStateFlow(0L)
        internal val refreshVersion: StateFlow<Long> = _refreshVersion.asStateFlow()

        /**
         * Signals any active Glance 1.2.0 composition (~45s session) to reload Room state and
         * also triggers [updateAll] to wake idle widget sessions.
         */
        suspend fun refreshAll(context: Context) {
            _refreshVersion.update { it + 1L }
            AttendanceWidget().updateAll(context)
        }
    }
}

@Composable
private fun AttendanceWidgetContent(
    snapshot: WidgetSnapshot,
    palette: WidgetPalette,
    layoutSpec: WidgetLayoutSpec,
) {
    val badgeBg = if (snapshot.isOnTrack) palette.badgeBgOnTrack else palette.badgeBgAlert
    val badgeFg = if (snapshot.isOnTrack) palette.badgeFgOnTrack else palette.badgeFgAlert
    val visibleClasses = snapshot.remainingClasses.take(layoutSpec.maxVisibleClasses)

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ImageProvider(palette.bgDrawable))
            .clickable(actionStartActivity<MainActivity>())
            .padding(layoutSpec.outerPadding),
    ) {
        // Header Row: Semester pill + live overall % badge + compact refresh button
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = GlanceModifier
                    .defaultWeight(),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    modifier = GlanceModifier
                        .background(ImageProvider(palette.pillDrawable))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = WidgetFormatters.formatSemesterBadge(snapshot.semesterName),
                        style = TextStyle(
                            color = ColorProvider(palette.textPrimary),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                }
            }

            Spacer(modifier = GlanceModifier.width(6.dp))

            Box(
                modifier = GlanceModifier
                    .background(ImageProvider(badgeBg))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                val badgeLabel = if (snapshot.isOnTrack || !snapshot.hasActiveSemester) {
                    snapshot.percentageText
                } else {
                    "● ${snapshot.percentageText}"
                }
                Text(
                    text = badgeLabel,
                    style = TextStyle(
                        color = ColorProvider(badgeFg),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    ),
                    maxLines = 1,
                )
            }

            Spacer(modifier = GlanceModifier.width(6.dp))

            Box(
                modifier = GlanceModifier
                    .size(layoutSpec.headerButtonSize)
                    .background(ImageProvider(palette.iconBtnDrawable))
                    .clickable(actionRunCallback<RefreshAttendanceWidgetAction>()),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_refresh),
                    contentDescription = "Refresh widget",
                    colorFilter = ColorFilter.tint(ColorProvider(palette.textPrimary)),
                    modifier = GlanceModifier.size(15.dp),
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(layoutSpec.headerBottomGap))

        if (snapshot.hasActiveSemester && visibleClasses.isNotEmpty()) {
            if (layoutSpec.showSectionHeader) {
                Text(
                    text = WidgetFormatters.remainingHeaderText(snapshot),
                    style = TextStyle(
                        color = ColorProvider(palette.textSecondary),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )

                Spacer(modifier = GlanceModifier.height(5.dp))
            }

            Column(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(ImageProvider(palette.surfaceDrawable))
                    .padding(horizontal = 10.dp, vertical = layoutSpec.rowVerticalPadding),
            ) {
                visibleClasses.forEachIndexed { index, item ->
                    if (index > 0) {
                        Spacer(modifier = GlanceModifier.height(layoutSpec.rowGap))
                    }
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${item.subjectName} · ${item.componentLabel}",
                            style = TextStyle(
                                color = ColorProvider(palette.textPrimary),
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
                                color = ColorProvider(palette.textSecondary),
                                fontSize = 11.sp,
                            ),
                            maxLines = 1,
                        )
                        Spacer(modifier = GlanceModifier.width(8.dp))
                        Text(
                            text = item.subjectPercentText,
                            style = TextStyle(
                                color = ColorProvider(
                                    if (item.isSubjectOnTrack) palette.textPrimary else palette.textAlert,
                                ),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }

            if (layoutSpec.showOverflowLine && snapshot.remainingCount > visibleClasses.size) {
                val extra = snapshot.remainingCount - visibleClasses.size
                Spacer(modifier = GlanceModifier.height(4.dp))
                Text(
                    text = "+$extra more today",
                    style = TextStyle(
                        color = ColorProvider(palette.textSecondary),
                        fontSize = 10.sp,
                    ),
                    maxLines = 1,
                )
            }
        } else {
            // Balanced Status Footer Card (no remaining classes, holiday, no classes yet, or no semester)
            Column(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(ImageProvider(palette.surfaceDrawable))
                    .padding(horizontal = 10.dp, vertical = layoutSpec.footerVerticalPadding),
            ) {
                Text(
                    text = WidgetFormatters.footerHeadline(snapshot),
                    style = TextStyle(
                        color = ColorProvider(palette.textPrimary),
                        fontSize = layoutSpec.footerHeadlineSizeSp.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = if (snapshot.hasActiveSemester && snapshot.totalCountedUnits > 0L) {
                            FontFamily.Monospace
                        } else {
                            FontFamily.SansSerif
                        },
                    ),
                    maxLines = 1,
                )

                if (layoutSpec.showFooterSubtitle) {
                    Spacer(modifier = GlanceModifier.height(2.dp))

                    Text(
                        text = WidgetFormatters.footerSubtitle(snapshot),
                        style = TextStyle(
                            color = ColorProvider(
                                if (snapshot.hasActiveSemester && !snapshot.isOnTrack && !snapshot.isTodayHoliday) {
                                    palette.textAlert
                                } else {
                                    palette.textSecondary
                                },
                            ),
                            fontSize = 11.sp,
                        ),
                        maxLines = 1,
                    )
                }

                if (layoutSpec.showOpenTodayChip) {
                    Spacer(modifier = GlanceModifier.height(8.dp))

                    Box(
                        modifier = GlanceModifier
                            .background(ImageProvider(palette.pillDrawable))
                            .clickable(actionStartActivity<MainActivity>())
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Open Today →",
                            style = TextStyle(
                                color = ColorProvider(palette.textPrimary),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
