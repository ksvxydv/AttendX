package io.github.ksvxydv.attendx.ui.analytics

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import io.github.ksvxydv.attendx.domain.AttendanceStanding
import io.github.ksvxydv.attendx.domain.AttendanceTrendPoint
import io.github.ksvxydv.attendx.domain.ProjectionSummary
import io.github.ksvxydv.attendx.domain.TrendGranularity
import io.github.ksvxydv.attendx.ui.components.AttendXFormatters
import io.github.ksvxydv.attendx.ui.components.StandingBadge

/** Analytics screen showing Vico attendance trend charts and ProjectionEngine semester-end forecasts. */
@Composable
fun AnalyticsScreen(
    modifier: Modifier = Modifier,
    viewModel: AnalyticsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    if (uiState.isLoading) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    if (uiState.subjects.isEmpty()) {
        AnalyticsEmptySubjectsState(modifier = modifier)
        return
    }

    val selected = uiState.selectedSubject ?: return

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "overall_banner") {
            OverallAnalyticsCard(uiState = uiState)
        }

        item(key = "subject_selector") {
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

@Composable
private fun AnalyticsEmptySubjectsState(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Insights,
                    contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "No Active Subjects Yet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (BuildConfig.DEBUG) {
                        "Add subjects and log classes (or seed sample data in Settings on debug builds) to see attendance trends and semester-end projections."
                    } else {
                        "Add subjects and log classes to see attendance trends and semester-end projections."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun OverallAnalyticsCard(uiState: AnalyticsUiState) {
    val summary = uiState.overallSummary
    val semesterName = uiState.activeSemester?.name ?: "Semester"
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "$semesterName · Overall",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = AttendXFormatters.formatPercentFromHundredths(summary.percentageHundredths),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${summary.presentUnits}/${summary.totalCountedUnits} counted units · Target ${summary.targetPercent}%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StandingBadge(standing = summary.standing)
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
    val targetLineColor = MaterialTheme.colorScheme.error

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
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
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val pctText = AttendXFormatters.formatPercentFromHundredths(
                            item.summary.percentageHundredths,
                        )
                        Text(
                            text = "$pctText (${item.summary.presentUnits}/${item.summary.totalCountedUnits}u) · Target ${item.effectiveTargetPercent}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                StandingBadge(standing = item.summary.standing)
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                TrendGranularity.entries.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = granularity == option,
                        onClick = { onGranularityChange(option) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = TrendGranularity.entries.size,
                        ),
                        label = {
                            Text(
                                text = when (option) {
                                    TrendGranularity.WEEKLY -> "Weekly"
                                    TrendGranularity.MONTHLY -> "Monthly"
                                },
                            )
                        },
                    )
                }
            }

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
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Period: +${latest.periodPresentUnits}u / -${latest.periodAbsentUnits}u",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SubjectZeroLoggedClassesBox(hasBaselineOnly: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ShowChart,
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = if (hasBaselineOnly) {
                    "No classes logged after baseline yet"
                } else {
                    "0 logged classes"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Mark classes as Present or Absent in Today or Calendar to plot weekly and monthly attendance trends.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    val targetLabelBackground = rememberShapeComponent(
        fill = Fill(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.9f)),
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
                subjectColor.copy(alpha = 0.28f),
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

    val chart = rememberCartesianChart(
        lineLayer,
        startAxis = VerticalAxis.rememberStart(
            valueFormatter = yAxisFormatter,
            itemPlacer = VerticalAxis.ItemPlacer.count({ 5 }),
        ),
        bottomAxis = HorizontalAxis.rememberBottom(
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

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Semester-End Projection",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProjectionStatBox(
                    label = "Remaining",
                    value = "${projection.remainingScheduledUnits}u",
                    subtitle = "excl. holidays",
                    modifier = Modifier.weight(1f),
                )
                ProjectionStatBox(
                    label = "Projected Total",
                    value = "${projection.projectedTotalUnits}u",
                    subtitle = "need ${projection.requiredPresentUnits}u",
                    modifier = Modifier.weight(1f),
                )
                ProjectionStatBox(
                    label = "Max Possible",
                    value = AttendXFormatters.formatPercentFromHundredths(
                        projection.maxPossiblePercentageHundredths,
                    ),
                    subtitle = "${projection.maxPossiblePresentUnits}u max",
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
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    val (icon, title, body, containerColor, contentColor) = when {
        projection.projectedTotalUnits == 0L -> OutcomeBannerStyle(
            icon = Icons.Outlined.EventBusy,
            title = "No logged or scheduled classes",
            body = "Add timetable slots or log classes to forecast semester-end standing.",
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        !projection.canAchieveTarget -> {
            val maxPct = AttendXFormatters.formatPercentFromHundredths(
                projection.maxPossiblePercentageHundredths,
            )
            OutcomeBannerStyle(
                icon = Icons.Outlined.WarningAmber,
                title = "Shortfall warning · Target ${projection.targetPercent}% unreachable",
                body = "Even attending all ${projection.remainingScheduledUnits} remaining unit(s) reaches $maxPct (${projection.maxPossiblePresentUnits}/${projection.projectedTotalUnits}u; needs ${projection.requiredPresentUnits}u).",
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
        hasZeroLogged -> OutcomeBannerStyle(
            icon = Icons.Outlined.Insights,
            title = "Fresh start · ${projection.remainingScheduledUnits}u upcoming",
            body = "Attend at least ${projection.mustAttendRemainingUnits} of ${projection.remainingScheduledUnits} remaining unit(s) (can skip ${projection.canSkipRemainingUnits}u) to finish at ${projection.targetPercent}%+.",
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        projection.canSkipRemainingUnits > 0L -> OutcomeBannerStyle(
            icon = Icons.Outlined.CheckCircle,
            title = "Can skip ${projection.canSkipRemainingUnits} more unit(s)",
            body = "Attend ${projection.mustAttendRemainingUnits} of ${projection.remainingScheduledUnits} remaining unit(s) to finish at ${projection.targetPercent}%+.",
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        projection.mustAttendRemainingUnits > 0L -> OutcomeBannerStyle(
            icon = Icons.Outlined.WarningAmber,
            title = "Must attend all ${projection.mustAttendRemainingUnits} remaining unit(s)",
            body = "Zero skips left — attending every remaining scheduled class reaches ${projection.targetPercent}%.",
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        )
        else -> OutcomeBannerStyle(
            icon = Icons.Outlined.CheckCircle,
            title = "Target secured for this semester",
            body = "All scheduled classes are complete and your ${projection.targetPercent}% target is met.",
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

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
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "All Subjects Forecast",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            subjects.forEachIndexed { index, item ->
                if (index > 0) {
                    HorizontalDivider()
                }
                val isSelected = item.subject.id == selectedSubjectId
                val forecastText = when {
                    item.projection.projectedTotalUnits == 0L -> "No classes"
                    !item.projection.canAchieveTarget -> "Shortfall"
                    item.projection.canSkipRemainingUnits > 0L ->
                        "Skip ${item.projection.canSkipRemainingUnits}u"
                    item.projection.mustAttendRemainingUnits > 0L ->
                        "Need ${item.projection.mustAttendRemainingUnits}u"
                    else -> "On target"
                }
                val forecastColor = when {
                    item.projection.projectedTotalUnits == 0L ->
                        MaterialTheme.colorScheme.onSurfaceVariant
                    !item.projection.canAchieveTarget -> MaterialTheme.colorScheme.error
                    item.projection.canSkipRemainingUnits == 0L && item.projection.mustAttendRemainingUnits > 0L ->
                        MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.primary
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectSubject(item.subject.id) }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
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
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val pctText = AttendXFormatters.formatPercentFromHundredths(
                                item.summary.percentageHundredths,
                            )
                            Text(
                                text = "$pctText · ${item.projection.remainingScheduledUnits}u left · target ${item.effectiveTargetPercent}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = forecastText,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = forecastColor,
                    )
                }
            }
        }
    }
}
