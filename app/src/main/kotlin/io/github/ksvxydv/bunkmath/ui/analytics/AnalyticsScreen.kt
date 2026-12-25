package io.github.ksvxydv.bunkmath.ui.analytics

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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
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
import io.github.ksvxydv.bunkmath.BuildConfig
import io.github.ksvxydv.bunkmath.domain.AttendanceSimulator
import io.github.ksvxydv.bunkmath.domain.AttendanceStanding
import io.github.ksvxydv.bunkmath.domain.AttendanceTrendPoint
import io.github.ksvxydv.bunkmath.domain.LeaveImpactStatus
import io.github.ksvxydv.bunkmath.domain.LeavePlanResult
import io.github.ksvxydv.bunkmath.domain.ProjectionSummary
import io.github.ksvxydv.bunkmath.domain.TrendGranularity
import io.github.ksvxydv.bunkmath.platform.report.MonochromeReportRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.ksvxydv.bunkmath.ui.components.AttendanceEligibilityBar
import io.github.ksvxydv.bunkmath.ui.components.BunkMathDatePickerDialog
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.CosmicHeroPanel
import io.github.ksvxydv.bunkmath.ui.components.DatePickerField
import io.github.ksvxydv.bunkmath.ui.components.StandingBadge
import io.github.ksvxydv.bunkmath.ui.components.StripeCard
import io.github.ksvxydv.bunkmath.ui.components.motion.AnalyticsSkeletonPlaceholder
import io.github.ksvxydv.bunkmath.ui.components.motion.GlidingSegmentedControl
import io.github.ksvxydv.bunkmath.ui.components.motion.MaskedReveal
import io.github.ksvxydv.bunkmath.ui.components.motion.SkeletonHandoff
import io.github.ksvxydv.bunkmath.ui.components.motion.rubberBandOverscroll
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import io.github.ksvxydv.bunkmath.ui.theme.CosmosPureWhite
import io.github.ksvxydv.bunkmath.ui.theme.LightCoolStone
import io.github.ksvxydv.bunkmath.ui.theme.LightHeroBorder
import io.github.ksvxydv.bunkmath.ui.theme.LightObsidianInk

/** Analytics screen showing Vico attendance trend charts and ProjectionEngine semester-end forecasts. */
@Composable
fun AnalyticsScreen(
    modifier: Modifier = Modifier,
    viewModel: AnalyticsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isExportingReport by remember { mutableStateOf(false) }

    fun exportReport(asPdf: Boolean) {
        if (isExportingReport) return
        isExportingReport = true
        scope.launch {
            try {
                val reportData = viewModel.buildReportData()
                val file = withContext(Dispatchers.IO) {
                    if (asPdf) {
                        MonochromeReportRenderer.renderPdf(context, reportData)
                    } else {
                        MonochromeReportRenderer.renderPng(context, reportData)
                    }
                }
                MonochromeReportRenderer.shareReportFile(
                    context = context,
                    file = file,
                    mimeType = if (asPdf) "application/pdf" else "image/png",
                    chooserTitle = "Share Attendance Report",
                )
            } finally {
                isExportingReport = false
            }
        }
    }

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
                        val extColors = BunkMathThemeTokens.colors
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(
                                items = uiState.subjects,
                                key = { it.subject.id },
                            ) { item ->
                                val isSelected = item.subject.id == selected.subject.id
                                val pctText = BunkMathFormatters.formatPercentFromHundredths(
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

                    item(key = "what_if_simulator_card") {
                        WhatIfSimulatorCard(
                            selectedSubject = selected,
                            overallSummary = uiState.overallSummary,
                        )
                    }

                    uiState.leavePlan?.let { leavePlan ->
                        item(key = "leave_planner_card") {
                            LeavePlannerCard(
                                plan = leavePlan,
                                fromEpochDay = uiState.leaveFromEpochDay,
                                toEpochDay = uiState.leaveToEpochDay,
                                onRangeChange = viewModel::setLeaveDateRange,
                            )
                        }
                    }

                    item(key = "all_projections_card") {
                        AllSubjectsProjectionOverviewCard(
                            subjects = uiState.subjects,
                            selectedSubjectId = selected.subject.id,
                            onSelectSubject = viewModel::selectSubject,
                        )
                    }

                    item(key = "export_report_card") {
                        ExportReportCard(
                            isBusy = isExportingReport,
                            onExportPdf = { exportReport(asPdf = true) },
                            onExportPng = { exportReport(asPdf = false) },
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
                    imageVector = BunkMathIcons.AnalyticsOutlined,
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
                    color = BunkMathThemeTokens.colors.muted,
                )
            }
        }
    }
}

@Composable
private fun OverallAnalyticsCard(uiState: AnalyticsUiState) {
    val summary = uiState.overallSummary
    val semesterName = uiState.activeSemester?.name ?: "Semester"
    val extColors = BunkMathThemeTokens.colors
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
                        text = BunkMathFormatters.formatPercentFromHundredths(summary.percentageHundredths),
                        style = BunkMathMetricText.DigitalDisplay,
                        color = extColors.heroContent,
                    )
                    Text(
                        text = "${summary.presentUnits} attended · ${summary.absentUnits} missed · Target ${summary.targetPercent}%",
                        style = BunkMathMetricText.Code,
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
    val targetLineColor = BunkMathThemeTokens.statusColors.absentAccent
    val extColors = BunkMathThemeTokens.colors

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
                        val pctText = BunkMathFormatters.formatPercentFromHundredths(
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
                val latestPct = BunkMathFormatters.formatPercentFromHundredths(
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
                        style = BunkMathMetricText.Code,
                        color = extColors.muted,
                    )
                }
            }
        }
    }
}

@Composable
private fun SubjectZeroLoggedClassesBox(hasBaselineOnly: Boolean) {
    val extColors = BunkMathThemeTokens.colors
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
                imageVector = BunkMathIcons.AnalyticsOutlined,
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
    val extColors = BunkMathThemeTokens.colors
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
                    value = BunkMathFormatters.formatPercentFromHundredths(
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
    val extColors = BunkMathThemeTokens.colors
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
                style = BunkMathMetricText.Title,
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
    val statusColors = BunkMathThemeTokens.statusColors
    val extColors = BunkMathThemeTokens.colors

    val (icon, title, body, containerColor, contentColor) = when {
        projection.projectedTotalUnits == 0L -> OutcomeBannerStyle(
            icon = BunkMathIcons.CancelDay,
            title = "No logged or scheduled classes",
            body = "Add timetable slots or log classes to forecast semester-end standing.",
            containerColor = extColors.subtleSurface,
            contentColor = extColors.muted,
        )
        !projection.canAchieveTarget -> {
            val maxPct = BunkMathFormatters.formatPercentFromHundredths(
                projection.maxPossiblePercentageHundredths,
            )
            OutcomeBannerStyle(
                icon = BunkMathIcons.Warning,
                title = "Shortfall warning · Target ${projection.targetPercent}% unreachable",
                body = "Even attending all ${projection.remainingScheduledUnits} remaining ${classWord(projection.remainingScheduledUnits)} reaches $maxPct (${projection.maxPossiblePresentUnits}/${projection.projectedTotalUnits} classes; need ${projection.requiredPresentUnits}).",
                containerColor = statusColors.absentSoftContainer,
                contentColor = statusColors.onAbsentSoft,
            )
        }
        hasZeroLogged -> OutcomeBannerStyle(
            icon = BunkMathIcons.AnalyticsOutlined,
            title = "Fresh start · ${projection.remainingScheduledUnits} upcoming",
            body = "Attend at least ${projection.mustAttendRemainingUnits} of ${projection.remainingScheduledUnits} remaining ${classWord(projection.remainingScheduledUnits)} (can skip ${projection.canSkipRemainingUnits}) to finish at ${projection.targetPercent}%+.",
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        projection.canSkipRemainingUnits > 0L -> OutcomeBannerStyle(
            icon = BunkMathIcons.CheckCircle,
            title = "Can skip ${projection.canSkipRemainingUnits} more ${classWord(projection.canSkipRemainingUnits)}",
            body = "Attend ${projection.mustAttendRemainingUnits} of ${projection.remainingScheduledUnits} remaining ${classWord(projection.remainingScheduledUnits)} to finish at ${projection.targetPercent}%+.",
            containerColor = statusColors.presentSoftContainer,
            contentColor = statusColors.onPresentSoft,
        )
        projection.mustAttendRemainingUnits > 0L -> OutcomeBannerStyle(
            icon = BunkMathIcons.Warning,
            title = "Must attend all ${projection.mustAttendRemainingUnits} remaining ${classWord(projection.mustAttendRemainingUnits)}",
            body = "Zero skips left — attending every remaining scheduled class reaches ${projection.targetPercent}%.",
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        )
        else -> OutcomeBannerStyle(
            icon = BunkMathIcons.CheckCircle,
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
    val extColors = BunkMathThemeTokens.colors
    val statusColors = BunkMathThemeTokens.statusColors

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
                            val pctText = BunkMathFormatters.formatPercentFromHundredths(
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
                        style = BunkMathMetricText.Code,
                        color = forecastColor,
                    )
                }
            }
        }
    }
}

private enum class SimulatorScope {
    SUBJECT,
    OVERALL,
}

@Composable
private fun WhatIfSimulatorCard(
    selectedSubject: SubjectAnalyticsUiState,
    overallSummary: io.github.ksvxydv.bunkmath.domain.AttendanceSummary,
) {
    val extColors = BunkMathThemeTokens.colors
    val statusColors = BunkMathThemeTokens.statusColors

    var scopeIndex by rememberSaveable { mutableIntStateOf(0) }
    var attendCount by rememberSaveable(selectedSubject.subject.id, scopeIndex) { mutableIntStateOf(0) }
    var skipCount by rememberSaveable(selectedSubject.subject.id, scopeIndex) { mutableIntStateOf(0) }
    var unitsPerClass by rememberSaveable { mutableIntStateOf(1) }

    val activeScope = SimulatorScope.entries.getOrElse(scopeIndex) { SimulatorScope.SUBJECT }
    val baseSummary = if (activeScope == SimulatorScope.SUBJECT) {
        selectedSubject.summary
    } else {
        overallSummary
    }
    val simulation = remember(baseSummary, attendCount, skipCount, unitsPerClass) {
        AttendanceSimulator.simulate(
            current = baseSummary,
            attendClasses = attendCount,
            skipClasses = skipCount,
            unitsPerClass = unitsPerClass,
        )
    }

    val deltaHundredths = simulation.deltaHundredths
    val deltaColor = when {
        deltaHundredths == null || deltaHundredths == 0 -> extColors.muted
        deltaHundredths > 0 -> statusColors.onPresentSoft
        else -> statusColors.onAbsentSoft
    }

    val standingLine = when (val standing = simulation.simulated.standing) {
        AttendanceStanding.NoClasses -> "Add attend or skip classes to simulate."
        is AttendanceStanding.Safe -> if (standing.canSkipUnits > 0L) {
            "Safe · Buffer: ${standing.canSkipUnits} ${classWord(standing.canSkipUnits)} remaining"
        } else {
            "Right on ${simulation.simulated.targetPercent}% · 0 buffer left"
        }
        is AttendanceStanding.MustAttend ->
            "Below ${simulation.simulated.targetPercent}% · Attend ${standing.mustAttendUnits} consecutive ${classWord(standing.mustAttendUnits)} to recover"
        AttendanceStanding.ImpossibleToRecover ->
            "Cannot recover to ${simulation.simulated.targetPercent}% once missed"
    }

    StripeCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "What-If Simulator",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = if (activeScope == SimulatorScope.SUBJECT) {
                            "${selectedSubject.subject.name} · Target ${baseSummary.targetPercent}%"
                        } else {
                            "Overall Semester · Target ${baseSummary.targetPercent}%"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = extColors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (attendCount > 0 || skipCount > 0) {
                    TextButton(
                        onClick = {
                            attendCount = 0
                            skipCount = 0
                        },
                    ) {
                        Text("Reset", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            GlidingSegmentedControl(
                options = SimulatorScope.entries,
                selectedIndex = scopeIndex,
                onSelect = { index, _ -> scopeIndex = index },
                labelProvider = { scope ->
                    when (scope) {
                        SimulatorScope.SUBJECT -> selectedSubject.subject.code ?: "Subject"
                        SimulatorScope.OVERALL -> "Overall"
                    }
                },
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = extColors.subtleSurface,
                border = BorderStroke(1.dp, extColors.border),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Text(
                            text = BunkMathFormatters.formatPercentFromHundredths(
                                simulation.simulated.percentageHundredths,
                            ),
                            style = BunkMathMetricText.DigitalDisplay,
                            color = if (simulation.simulated.isOnTrack) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                statusColors.onAbsentSoft
                            },
                        )
                        Surface(
                            shape = CircleShape,
                            color = extColors.cardBackground,
                            border = BorderStroke(1.dp, extColors.border),
                        ) {
                            Text(
                                text = simulation.deltaFormatted,
                                style = BunkMathMetricText.Code,
                                color = deltaColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Text(
                        text = "${simulation.simulated.presentUnits} / ${simulation.simulated.totalCountedUnits} units · $standingLine",
                        style = MaterialTheme.typography.bodySmall,
                        color = extColors.muted,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Units per class",
                    style = MaterialTheme.typography.labelMedium,
                    color = extColors.muted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2, 3).forEach { unit ->
                        val selected = unitsPerClass == unit
                        FilterChip(
                            selected = selected,
                            onClick = { unitsPerClass = unit },
                            shape = CircleShape,
                            label = {
                                Text(
                                    text = "${unit}x",
                                    style = BunkMathMetricText.Code,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = extColors.subtleSurface,
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = extColors.border,
                                selectedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }
                }
            }

            SimulatorStepperRow(
                label = "Attend next",
                count = attendCount,
                unitsPerClass = unitsPerClass,
                onDecrement = { if (attendCount > 0) attendCount-- },
                onIncrement = { if (attendCount < 50) attendCount++ },
            )
            SimulatorStepperRow(
                label = "Skip next",
                count = skipCount,
                unitsPerClass = unitsPerClass,
                onDecrement = { if (skipCount > 0) skipCount-- },
                onIncrement = { if (skipCount < 50) skipCount++ },
            )
        }
    }
}

@Composable
private fun SimulatorStepperRow(
    label: String,
    count: Int,
    unitsPerClass: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
) {
    val extColors = BunkMathThemeTokens.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (unitsPerClass > 1 && count > 0) {
                Text(
                    text = "${count * unitsPerClass} units total",
                    style = BunkMathMetricText.Code,
                    color = extColors.muted,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDecrement, enabled = count > 0) {
                Icon(BunkMathIcons.Minus, contentDescription = "Decrease $label")
            }
            Text(
                text = "$count",
                style = BunkMathMetricText.Title,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            IconButton(onClick = onIncrement) {
                Icon(BunkMathIcons.Plus, contentDescription = "Increase $label")
            }
        }
    }
}

@Composable
private fun LeavePlannerCard(
    plan: LeavePlanResult,
    fromEpochDay: Long,
    toEpochDay: Long,
    onRangeChange: (Long, Long) -> Unit,
) {
    val extColors = BunkMathThemeTokens.colors
    val statusColors = BunkMathThemeTokens.statusColors
    var pickingFrom by rememberSaveable { mutableStateOf(false) }
    var pickingTo by rememberSaveable { mutableStateOf(false) }

    StripeCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Leave Planner",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Read-only preview · excludes holidays and weekends",
                    style = MaterialTheme.typography.bodySmall,
                    color = extColors.muted,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DatePickerField(
                    label = "From",
                    epochDay = fromEpochDay,
                    onClick = { pickingFrom = true },
                    modifier = Modifier.weight(1f),
                )
                DatePickerField(
                    label = "To",
                    epochDay = toEpochDay,
                    onClick = { pickingTo = true },
                    modifier = Modifier.weight(1f),
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = extColors.subtleSurface,
                border = BorderStroke(1.dp, extColors.border),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${plan.totalMissedClassesCount} ${classWord(plan.totalMissedClassesCount.toLong())} · ${plan.totalMissedUnits} units",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = buildString {
                                append("${plan.safeCount} safe · ${plan.belowTargetCount} below target")
                                if (plan.excludedHolidayDays > 0) {
                                    append(" · ${plan.excludedHolidayDays} holiday skipped")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = extColors.muted,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = BunkMathFormatters.formatPercentFromHundredths(
                                plan.overallSimulation.simulated.percentageHundredths,
                            ),
                            style = BunkMathMetricText.Title,
                            color = if (plan.overallSimulation.simulated.isOnTrack) {
                                statusColors.onPresentSoft
                            } else {
                                statusColors.onAbsentSoft
                            },
                        )
                        Text(
                            text = plan.overallSimulation.deltaFormatted,
                            style = BunkMathMetricText.Code,
                            color = extColors.muted,
                        )
                    }
                }
            }

            plan.subjectImpacts.forEachIndexed { index, impact ->
                if (index > 0) {
                    HorizontalDivider(color = extColors.border)
                }
                val (badgeLabel, badgeColor) = when (impact.impactStatus) {
                    LeaveImpactStatus.NO_CLASSES_IN_RANGE -> "No classes" to extColors.muted
                    LeaveImpactStatus.STAYS_SAFE -> "Safe" to statusColors.onPresentSoft
                    LeaveImpactStatus.DROPS_BELOW_TARGET -> "Drops Low" to statusColors.onAbsentSoft
                    LeaveImpactStatus.STAYS_BELOW_TARGET -> "Below Target" to statusColors.onAbsentSoft
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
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
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(Color(impact.subject.colorArgb)),
                        )
                        Column {
                            Text(
                                text = impact.subject.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (impact.missedUnits > 0L) {
                                    "-${impact.missedUnits} units → ${
                                        BunkMathFormatters.formatPercentFromHundredths(
                                            impact.simulation.simulated.percentageHundredths,
                                        )
                                    } (${impact.simulation.deltaFormatted})"
                                } else {
                                    "Unchanged at ${
                                        BunkMathFormatters.formatPercentFromHundredths(
                                            impact.simulation.current.percentageHundredths,
                                        )
                                    }"
                                },
                                style = BunkMathMetricText.Code,
                                color = extColors.muted,
                            )
                        }
                    }
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                    )
                }
            }
        }
    }

    if (pickingFrom) {
        BunkMathDatePickerDialog(
            initialEpochDay = fromEpochDay,
            onDismiss = { pickingFrom = false },
            onDateSelected = { selected ->
                pickingFrom = false
                val newTo = if (toEpochDay < selected) selected else toEpochDay
                onRangeChange(selected, newTo)
            },
        )
    }

    if (pickingTo) {
        BunkMathDatePickerDialog(
            initialEpochDay = toEpochDay,
            onDismiss = { pickingTo = false },
            onDateSelected = { selected ->
                pickingTo = false
                val newFrom = if (selected < fromEpochDay) selected else fromEpochDay
                onRangeChange(newFrom, selected)
            },
        )
    }
}

@Composable
private fun ExportReportCard(
    isBusy: Boolean,
    onExportPdf: () -> Unit,
    onExportPng: () -> Unit,
) {
    val extColors = BunkMathThemeTokens.colors
    StripeCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Export Report",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Generate a clean monochrome summary offline and share via Android share sheet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = extColors.muted,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onExportPdf,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, extColors.border),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Share PDF", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onExportPng,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, extColors.border),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Share PNG", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
