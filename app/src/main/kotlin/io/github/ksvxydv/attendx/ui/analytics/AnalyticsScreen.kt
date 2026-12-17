package io.github.ksvxydv.attendx.ui.analytics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.lineSeries
import com.patrykandpatrick.vico.compose.cartesian.decoration.HorizontalLine
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.common.DashedShape
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.Insets
import com.patrykandpatrick.vico.compose.common.Position
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberShapeComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.patrykandpatrick.vico.compose.m3.common.rememberM3VicoTheme
import io.github.ksvxydv.attendx.BuildConfig
import io.github.ksvxydv.attendx.domain.AttendanceTrendPoint
import io.github.ksvxydv.attendx.domain.ProjectionSummary
import io.github.ksvxydv.attendx.domain.TrendGranularity
import io.github.ksvxydv.attendx.ui.components.AttendanceEligibilityBar
import io.github.ksvxydv.attendx.ui.components.AttendXFormatters
import io.github.ksvxydv.attendx.ui.components.AttendXIcons
import io.github.ksvxydv.attendx.ui.components.CosmicHeroPanel
import io.github.ksvxydv.attendx.ui.components.StandingBadge
import io.github.ksvxydv.attendx.ui.components.StripeCard
import io.github.ksvxydv.attendx.ui.components.motion.AnalyticsSkeletonPlaceholder
import io.github.ksvxydv.attendx.ui.components.motion.GlidingSegmentedControl
import io.github.ksvxydv.attendx.ui.components.motion.MaskedReveal
import io.github.ksvxydv.attendx.ui.components.motion.SkeletonHandoff
import io.github.ksvxydv.attendx.ui.components.motion.rubberBandOverscroll
import io.github.ksvxydv.attendx.ui.theme.AttendXMetricText
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
import io.github.ksvxydv.attendx.ui.theme.CosmosPureWhite
import io.github.ksvxydv.attendx.ui.theme.LightCoolStone
import io.github.ksvxydv.attendx.ui.theme.LightHeroBorder
import io.github.ksvxydv.attendx.ui.theme.LightObsidianInk

/** Analytics screen showing Vico attendance trend charts and ProjectionEngine semester-end forecasts. */
@Composable
fun AnalyticsScreen(
    modifier: Modifier = Modifier,
    viewModel: AnalyticsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    SkeletonHandoff(
        isLoading = uiState.isLoading,
        modifier = modifier.fillMaxSize(),
        skeleton = { AnalyticsSkeletonPlaceholder() },
    ) {
        if (uiState.subjects.isEmpty()) {
            AnalyticsEmptySubjectsState(modifier = Modifier.fillMaxSize())
        } else {
            val selected = uiState.selectedSubject
            if (selected != null) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .rubberBandOverscroll(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    item(key = "overall_banner") {
                        MaskedReveal(replayKey = "analytics_hero") {
                            OverallAnalyticsCard(uiState = uiState)
                        }
                    }

                    item(key = "subject_selector") {
                        val extColors = AttendXThemeTokens.colors
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(
                                items = uiState.subjects,
                                key = { it.subject.id },
                            ) { item ->
                                val isSelected = item.subject.id == selected.subject.id
                                val pctText = AttendXFormatters.formatPercentFromHundredths(
                                    item.summary.percentageHundredths,
                                )
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { viewModel.selectSubject(item.subject.id) },
                                    shape = CircleShape,
                                    colors = if (extColors.isDark) {
                                        FilterChipDefaults.filterChipColors()
                                    } else {
                                        FilterChipDefaults.filterChipColors(
                                            containerColor = CosmosPureWhite,
                                            labelColor = extColors.muted,
                                            selectedContainerColor = LightCoolStone,
                                            selectedLabelColor = LightObsidianInk,
                                        )
                                    },
                                    border = if (extColors.isDark) {
                                        FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = isSelected,
                                        )
                                    } else {
                                        FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = isSelected,
                                            borderColor = LightHeroBorder,
                                            selectedBorderColor = LightObsidianInk.copy(alpha = 0.25f),
                                        )
                                    },
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(Color(item.subject.colorArgb)),
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = "${item.subject.code ?: item.subject.name} · $pctText",
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }

                    item(key = "trend_chart_card") {
                        SubjectTrendChartCard(
                            item = selected,
                            granularity = uiState.granularity,
                            onGranularityChange = viewModel::setGranularity,
                        )
                    }

                    item(key = "projection_card") {
                        SemesterProjectionCard(item = selected)
                    }

                    item(key = "all_projections_card") {
                        AllSubjectsProjectionOverviewCard(
                            subjects = uiState.subjects,
                            selectedSubjectId = selected.subject.id,
                            onSelectSubject = viewModel::selectSubject,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsEmptySubjectsState(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        StripeCard {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = AttendXIcons.AnalyticsOutlined,
                    contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "No Active Subjects Yet",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = if (BuildConfig.DEBUG) {
                        "Add subjects and log classes (or seed sample data in Settings on debug builds) to see attendance trends and semester-end projections."
                    } else {
                        "Add subjects and log classes to see attendance trends and semester-end projections."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = AttendXThemeTokens.colors.muted,
                )
            }
        }
    }
}

@Composable
private fun OverallAnalyticsCard(uiState: AnalyticsUiState) {
    val summary = uiState.overallSummary
    val semesterName = uiState.activeSemester?.name ?: "Semester"
    val extColors = AttendXThemeTokens.colors
    val progressFraction = (summary.percentageHundredths ?: 0) / 10_000f

    CosmicHeroPanel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "$semesterName · Overall",
                        style = MaterialTheme.typography.labelSmall,
                        color = extColors.heroMuted,
                    )
                    Text(
                        text = AttendXFormatters.formatPercentFromHundredths(summary.percentageHundredths),
                        style = AttendXMetricText.DigitalDisplay,
                        color = extColors.heroContent,
                    )
                    Text(
                        text = "${summary.presentUnits} attended · ${summary.absentUnits} missed · Target ${summary.targetPercent}%",
                        style = AttendXMetricText.Code,
                        color = extColors.heroMuted,
                    )
                }
                StandingBadge(
                    standing = summary.standing,
                    onDarkHero = extColors.isDark,
                )
            }
            AttendanceEligibilityBar(
                progressFraction = progressFraction,
                targetPercent = summary.targetPercent,
                isOnTrack = summary.isOnTrack,
                onDarkSurface = extColors.isDark,
            )
        }
    }
}

@Composable
private fun SubjectTrendChartCard(
    item: SubjectAnalyticsUiState,
    granularity: TrendGranularity,
    onGranularityChange: (TrendGranularity) -> Unit,
) {
    val subjectColor = Color(item.subject.colorArgb)
    val targetLineColor = AttendXThemeTokens.statusColors.absentAccent
    val extColors = AttendXThemeTokens.colors

    StripeCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(subjectColor),
                    )
                    Column {
                        Text(
                            text = item.subject.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val pctText = AttendXFormatters.formatPercentFromHundredths(
                            item.summary.percentageHundredths,
                        )
                        Text(
                            text = "$pctText (${item.summary.presentUnits}/${item.summary.totalCountedUnits} classes) · Target ${item.effectiveTargetPercent}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = extColors.muted,
                        )
                    }
                }
                StandingBadge(standing = item.summary.standing)
            }

            GlidingSegmentedControl(
                options = TrendGranularity.entries,
                selectedIndex = TrendGranularity.entries.indexOf(granularity),
                onSelect = { _, option -> onGranularityChange(option) },
                labelProvider = { option ->
                    when (option) {
                        TrendGranularity.WEEKLY -> "Weekly"
                        TrendGranularity.MONTHLY -> "Monthly"
                    }
                },
            )

            if (item.trendPoints.isEmpty()) {
                SubjectZeroLoggedClassesBox(
                    hasBaselineOnly = item.summary.totalCountedUnits > 0L,
                )
            } else {
                AttendanceTrendVicoChart(
                    points = item.trendPoints,
                    subjectColor = subjectColor,
                    targetPercent = item.effectiveTargetPercent,
                    targetLineColor = targetLineColor,
                )

                val latest = item.trendPoints.last()
                val latestPct = AttendXFormatters.formatPercentFromHundredths(
                    latest.cumulativeSummary.percentageHundredths,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Latest (${latest.label}): $latestPct",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Normal,
                    )
                    Text(
                        text = "Period: +${latest.periodPresentUnits} / -${latest.periodAbsentUnits}",
                        style = AttendXMetricText.Code,
                        color = extColors.muted,
                    )
                }
            }
        }
    }
}

@Composable
private fun SubjectZeroLoggedClassesBox(hasBaselineOnly: Boolean) {
    val extColors = AttendXThemeTokens.colors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(6.dp),
        color = extColors.subtleSurface,
        border = BorderStroke(1.dp, extColors.border),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = AttendXIcons.AnalyticsOutlined,
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = extColors.muted,
            )
            Text(
                text = if (hasBaselineOnly) {
                    "No classes logged after baseline yet"
                } else {
                    "0 logged classes"
                },
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = "Mark classes as Present or Absent in Today or Calendar to plot weekly and monthly attendance trends.",
                style = MaterialTheme.typography.bodySmall,
                color = extColors.muted,
            )
        }
    }
}

@Composable
private fun AttendanceTrendVicoChart(
    points: List<AttendanceTrendPoint>,
    subjectColor: Color,
    targetPercent: Int,
    targetLineColor: Color,
) {
    val modelProducer = remember { CartesianChartModelProducer() }
    val scrollState = rememberVicoScrollState()

    LaunchedEffect(points) {
        val xValues = points.map { it.bucketIndex }
        val yValues = points.map { it.cumulativePercent ?: 0.0 }
        modelProducer.runTransaction {
            lineSeries {
                series(x = xValues, y = yValues)
            }
        }
    }

    val yAxisFormatter = remember {
        CartesianValueFormatter { _, value, _ -> "${value.toInt()}%" }
    }
    val xAxisFormatter = remember(points) {
        CartesianValueFormatter { _, value, _ ->
            val index = value.toInt()
            points.getOrNull(index)?.label ?: ""
        }
    }

    val targetLineComponent = rememberLineComponent(
        fill = Fill(targetLineColor),
        thickness = 1.5.dp,
        shape = DashedShape(
            shape = RectangleShape,
            dashLength = 6.dp,
            gapLength = 4.dp,
        ),
    )
    val extColors = AttendXThemeTokens.colors
    val targetLabelBackground = rememberShapeComponent(
        fill = Fill(
            if (extColors.isDark) {
                extColors.heroBackground
            } else {
                extColors.cardBackground.copy(alpha = 0.92f)
            },
        ),
        shape = RoundedCornerShape(4.dp),
    )
    val targetLabelComponent = rememberTextComponent(
        style = MaterialTheme.typography.labelSmall.copy(color = targetLineColor),
        padding = Insets(horizontal = 4.dp, vertical = 2.dp),
        background = targetLabelBackground,
    )
    val targetLine = remember(targetPercent, targetLineComponent, targetLabelComponent) {
        HorizontalLine(
            y = { targetPercent.toDouble() },
            line = targetLineComponent,
            labelComponent = targetLabelComponent,
            label = { "${targetPercent}% target" },
            horizontalLabelPosition = Position.Horizontal.End,
            verticalLabelPosition = Position.Vertical.Top,
        )
    }

    val areaGradient = remember(subjectColor) {
        Brush.verticalGradient(
            colors = listOf(
                subjectColor.copy(alpha = 0.24f),
                subjectColor.copy(alpha = 0.02f),
            ),
        )
    }

    val pointShape = rememberShapeComponent(
        fill = Fill(subjectColor),
        shape = CircleShape,
    )

    val lineLayer = rememberLineCartesianLayer(
        lineProvider = LineCartesianLayer.LineProvider.series(
            LineCartesianLayer.rememberLine(
                fill = LineCartesianLayer.LineFill.single(Fill(subjectColor)),
                areaFill = LineCartesianLayer.AreaFill.single(Fill(areaGradient)),
                pointProvider = LineCartesianLayer.PointProvider.single(
                    LineCartesianLayer.Point(
                        component = pointShape,
                        size = 7.dp,
                    ),
                ),
            ),
        ),
        rangeProvider = remember {
            CartesianLayerRangeProvider.fixed(minY = 0.0, maxY = 100.0)
        },
    )

    val axisLabelComponent = rememberTextComponent(
        style = MaterialTheme.typography.labelSmall.copy(color = extColors.muted),
    )
    val axisLineComponent = rememberLineComponent(
        fill = Fill(extColors.border),
        thickness = 1.dp,
    )
    val gridLineComponent = rememberLineComponent(
        fill = Fill(extColors.border),
        thickness = 1.dp,
        shape = DashedShape(
            shape = RectangleShape,
            dashLength = 4.dp,
            gapLength = 4.dp,
        ),
    )

    val chart = rememberCartesianChart(
        lineLayer,
        startAxis = VerticalAxis.rememberStart(
            label = axisLabelComponent,
            line = axisLineComponent,
            guideline = gridLineComponent,
            valueFormatter = yAxisFormatter,
            itemPlacer = VerticalAxis.ItemPlacer.count({ 5 }),
        ),
        bottomAxis = HorizontalAxis.rememberBottom(
            label = axisLabelComponent,
            line = axisLineComponent,
            guideline = gridLineComponent,
            valueFormatter = xAxisFormatter,
            itemPlacer = HorizontalAxis.ItemPlacer.aligned(),
        ),
        decorations = listOf(targetLine),
    )

    ProvideVicoTheme(rememberM3VicoTheme()) {
        CartesianChartHost(
            chart = chart,
            modelProducer = modelProducer,
            scrollState = scrollState,
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp),
        )
    }
}

@Composable
private fun SemesterProjectionCard(item: SubjectAnalyticsUiState) {
    val projection = item.projection
    val summary = item.summary

    StripeCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                text = "Semester-End Projection",
                style = MaterialTheme.typography.titleMedium,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProjectionStatBox(
                    label = "Remaining",
                    value = "${projection.remainingScheduledUnits}",
                    subtitle = "excl. holidays",
                    modifier = Modifier.weight(1f),
                )
                ProjectionStatBox(
                    label = "Projected",
                    value = "${projection.projectedTotalUnits}",
                    subtitle = "need ${projection.requiredPresentUnits}",
                    modifier = Modifier.weight(1f),
                )
                ProjectionStatBox(
                    label = "Max Possible",
                    value = AttendXFormatters.formatPercentFromHundredths(
                        projection.maxPossiblePercentageHundredths,
                    ),
                    subtitle = "${projection.maxPossiblePresentUnits} max",
                    modifier = Modifier.weight(1f),
                )
            }

            ProjectionOutcomeBanner(
                hasZeroLogged = summary.totalCountedUnits == 0L,
                projection = projection,
            )
        }
    }
}

@Composable
private fun ProjectionStatBox(
    label: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    val extColors = AttendXThemeTokens.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = extColors.subtleSurface,
        border = BorderStroke(1.dp, extColors.border),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = extColors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = AttendXMetricText.Title,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = extColors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ProjectionOutcomeBanner(
    hasZeroLogged: Boolean,
    projection: ProjectionSummary,
) {
    val statusColors = AttendXThemeTokens.statusColors
    val extColors = AttendXThemeTokens.colors

    val (icon, title, body, containerColor, contentColor) = when {
        projection.projectedTotalUnits == 0L -> OutcomeBannerStyle(
            icon = AttendXIcons.CancelDay,
            title = "No logged or scheduled classes",
            body = "Add timetable slots or log classes to forecast semester-end standing.",
            containerColor = extColors.subtleSurface,
            contentColor = extColors.muted,
        )
        !projection.canAchieveTarget -> {
            val maxPct = AttendXFormatters.formatPercentFromHundredths(
                projection.maxPossiblePercentageHundredths,
            )
            OutcomeBannerStyle(
                icon = AttendXIcons.Warning,
                title = "Shortfall warning · Target ${projection.targetPercent}% unreachable",
                body = "Even attending all ${projection.remainingScheduledUnits} remaining ${classWord(projection.remainingScheduledUnits)} reaches $maxPct (${projection.maxPossiblePresentUnits}/${projection.projectedTotalUnits} classes; need ${projection.requiredPresentUnits}).",
                containerColor = statusColors.absentSoftContainer,
                contentColor = statusColors.onAbsentSoft,
            )
        }
        hasZeroLogged -> OutcomeBannerStyle(
            icon = AttendXIcons.AnalyticsOutlined,
            title = "Fresh start · ${projection.remainingScheduledUnits} upcoming",
            body = "Attend at least ${projection.mustAttendRemainingUnits} of ${projection.remainingScheduledUnits} remaining ${classWord(projection.remainingScheduledUnits)} (can skip ${projection.canSkipRemainingUnits}) to finish at ${projection.targetPercent}%+.",
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        projection.canSkipRemainingUnits > 0L -> OutcomeBannerStyle(
            icon = AttendXIcons.CheckCircle,
            title = "Can skip ${projection.canSkipRemainingUnits} more ${classWord(projection.canSkipRemainingUnits)}",
            body = "Attend ${projection.mustAttendRemainingUnits} of ${projection.remainingScheduledUnits} remaining ${classWord(projection.remainingScheduledUnits)} to finish at ${projection.targetPercent}%+.",
            containerColor = statusColors.presentSoftContainer,
            contentColor = statusColors.onPresentSoft,
        )
        projection.mustAttendRemainingUnits > 0L -> OutcomeBannerStyle(
            icon = AttendXIcons.Warning,
            title = "Must attend all ${projection.mustAttendRemainingUnits} remaining ${classWord(projection.mustAttendRemainingUnits)}",
            body = "Zero skips left — attending every remaining scheduled class reaches ${projection.targetPercent}%.",
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        )
        else -> OutcomeBannerStyle(
            icon = AttendXIcons.CheckCircle,
            title = "Target secured for this semester",
            body = "All scheduled classes are complete and your ${projection.targetPercent}% target is met.",
            containerColor = statusColors.presentSoftContainer,
            contentColor = statusColors.onPresentSoft,
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, contentColor.copy(alpha = 0.22f)),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

private fun classWord(count: Long): String = if (count == 1L) "class" else "classes"

private data class OutcomeBannerStyle(
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val title: String,
    val body: String,
    val containerColor: Color,
    val contentColor: Color,
)

@Composable
private fun AllSubjectsProjectionOverviewCard(
    subjects: List<SubjectAnalyticsUiState>,
    selectedSubjectId: String,
    onSelectSubject: (String) -> Unit,
) {
    val extColors = AttendXThemeTokens.colors
    val statusColors = AttendXThemeTokens.statusColors

    StripeCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "All Subjects Forecast",
                style = MaterialTheme.typography.titleMedium,
            )
            subjects.forEachIndexed { index, item ->
                if (index > 0) {
                    HorizontalDivider(color = extColors.border)
                }
                val isSelected = item.subject.id == selectedSubjectId
                val forecastText = when {
                    item.projection.projectedTotalUnits == 0L -> "No classes"
                    !item.projection.canAchieveTarget -> "Shortfall"
                    item.projection.canSkipRemainingUnits > 0L ->
                        "Can skip ${item.projection.canSkipRemainingUnits}"
                    item.projection.mustAttendRemainingUnits > 0L ->
                        "Need ${item.projection.mustAttendRemainingUnits}"
                    else -> "On target"
                }
                val forecastColor = when {
                    item.projection.projectedTotalUnits == 0L -> extColors.muted
                    !item.projection.canAchieveTarget -> statusColors.onAbsentSoft
                    item.projection.canSkipRemainingUnits == 0L && item.projection.mustAttendRemainingUnits > 0L ->
                        extColors.cyanHighlight
                    else -> statusColors.onPresentSoft
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { onSelectSubject(item.subject.id) }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Color(item.subject.colorArgb)),
                        )
                        Column {
                            Text(
                                text = item.subject.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Light,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val pctText = AttendXFormatters.formatPercentFromHundredths(
                                item.summary.percentageHundredths,
                            )
                            Text(
                                text = "$pctText · ${item.projection.remainingScheduledUnits} left · target ${item.effectiveTargetPercent}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = extColors.muted,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = forecastText,
                        style = AttendXMetricText.Code,
                        color = forecastColor,
                    )
                }
            }
        }
    }
}
