package io.github.ksvxydv.attendx.ui.today

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BeachAccess
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.VideoCall
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ksvxydv.attendx.domain.AttendanceSummary
import io.github.ksvxydv.attendx.domain.model.AttendanceStatus
import io.github.ksvxydv.attendx.ui.components.AttendXFormatters
import io.github.ksvxydv.attendx.ui.components.AttendanceStatusPills
import io.github.ksvxydv.attendx.ui.components.ExtraClassBottomSheet
import io.github.ksvxydv.attendx.ui.components.StandingBadge
import kotlinx.coroutines.launch

/** Today Dashboard showing overall ring, catch-up banner, today's slots, and extra classes. */
@Composable
fun TodayScreen(
    modifier: Modifier = Modifier,
    viewModel: TodayViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    var showExtraClassSheet by remember { mutableStateOf(false) }
    var showCatchUpSheet by remember { mutableStateOf(false) }

    fun openMeetingUrl(rawUrl: String) {
        val normalized = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
            rawUrl
        } else {
            "https://$rawUrl"
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized))
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("No app found to open meeting link.")
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            if (uiState.activeSemester != null && uiState.subjects.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { showExtraClassSheet = true },
                    icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                    text = { Text("Extra Class") },
                )
            }
        },
    ) { innerPadding ->
        if (uiState.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "overall_ring") {
                OverallSummaryCard(
                    todayEpochDay = uiState.todayEpochDay,
                    summary = uiState.overallSummary,
                    ringProgressFraction = uiState.ringProgressFraction,
                )
            }

            if (uiState.unmarkedPastItems.isNotEmpty()) {
                item(key = "catch_up_banner") {
                    CatchUpBannerCard(
                        count = uiState.unmarkedPastItems.size,
                        onClick = { showCatchUpSheet = true },
                    )
                }
            }

            uiState.todayHoliday?.let { holiday ->
                item(key = "holiday_banner") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Outlined.BeachAccess, contentDescription = null)
                            Column {
                                Text(
                                    text = "Holiday: ${holiday.label}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Regular classes are excluded today.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "today_header") {
                Text(
                    text = "Today's Schedule",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            if (uiState.todaySlots.isEmpty() && uiState.todayExtraClasses.isEmpty()) {
                item(key = "empty_today") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Text(
                            text = when {
                                uiState.subjects.isEmpty() ->
                                    "Add subjects and timetable slots to see your daily classes here."
                                uiState.todayHoliday != null ->
                                    "Enjoy your holiday! Use Extra Class if you attended a makeup session."
                                else ->
                                    "No scheduled classes today. Tap Extra Class to log an unscheduled session."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(
                    items = uiState.todaySlots,
                    key = { it.slot.id },
                ) { item ->
                    TodaySlotCard(
                        item = item,
                        onSelectStatus = { status ->
                            viewModel.markSlot(item.slot, uiState.todayEpochDay, status)
                        },
                        onClearStatus = {
                            viewModel.unmarkSlot(item.slot.id, uiState.todayEpochDay)
                        },
                        onJoinMeeting = item.subject.meetingUrl?.let { url ->
                            { openMeetingUrl(url) }
                        },
                    )
                }

                items(
                    items = uiState.todayExtraClasses,
                    key = { "extra_${it.record.id}" },
                ) { item ->
                    TodayExtraClassCard(
                        item = item,
                        onSelectStatus = { status ->
                            viewModel.updateExtraClassStatus(item.record, status)
                        },
                        onDelete = {
                            viewModel.deleteExtraClass(item.record.id)
                        },
                    )
                }
            }

            item(key = "fab_spacer") {
                Spacer(modifier = Modifier.height(72.dp))
            }
        }
    }

    if (showExtraClassSheet) {
        ExtraClassBottomSheet(
            subjects = uiState.subjects,
            epochDay = uiState.todayEpochDay,
            onDismiss = { showExtraClassSheet = false },
            onSave = { subjectId, componentType, units, status, note ->
                viewModel.addExtraClass(
                    subjectId = subjectId,
                    componentType = componentType,
                    units = units,
                    status = status,
                    note = note,
                )
                showExtraClassSheet = false
            },
        )
    }

    if (showCatchUpSheet) {
        CatchUpBottomSheet(
            items = uiState.unmarkedPastItems,
            onDismiss = { showCatchUpSheet = false },
            onMark = { occurrence, status ->
                viewModel.markSlot(occurrence.slot, occurrence.epochDay, status)
            },
        )
    }
}

@Composable
private fun OverallSummaryCard(
    todayEpochDay: Long,
    summary: AttendanceSummary,
    ringProgressFraction: Float,
) {
    val ringTrackColor = MaterialTheme.colorScheme.surfaceVariant
    val ringActiveColor = if (summary.isOnTrack) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.error
    }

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
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Box(
                modifier = Modifier.size(96.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeWidth = 10.dp.toPx()
                    drawArc(
                        color = ringTrackColor,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = ringActiveColor,
                        startAngle = -90f,
                        sweepAngle = 360f * ringProgressFraction,
                        useCenter = false,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                    )
                }
                Text(
                    text = AttendXFormatters.formatPercentFromHundredths(summary.percentageHundredths),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = AttendXFormatters.formatWeekdayDate(todayEpochDay),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "${summary.presentUnits} / ${summary.totalCountedUnits} units attended",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Target ${summary.targetPercent}%" +
                        if (summary.excusedUnits > 0L) " · ${summary.excusedUnits}u excused" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                StandingBadge(standing = summary.standing)
            }
        }
    }
}

@Composable
private fun CatchUpBannerCard(
    count: Int,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.NotificationsActive,
                contentDescription = null,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$count unmarked past ${if (count == 1) "class" else "classes"}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Tap to catch up and keep your stats accurate.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                text = "Review",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun TodaySlotCard(
    item: TodaySlotItem,
    onSelectStatus: (AttendanceStatus) -> Unit,
    onClearStatus: () -> Unit,
    onJoinMeeting: (() -> Unit)?,
) {
    val slot = item.slot
    val subject = item.subject

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(6.dp)
                        .height(44.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(subject.colorArgb)),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = subject.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val meta = buildList {
                        add("${AttendXFormatters.componentLabel(slot.componentType)} · ${slot.units}u")
                        add(AttendXFormatters.formatTimeRange(slot.startTimeMinutes, slot.endTimeMinutes))
                        slot.roomNumber?.let { add(it) }
                    }
                    Text(
                        text = meta.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = AttendXFormatters.formatPercentFromHundredths(item.subjectSummary.percentageHundredths),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (item.subjectSummary.isOnTrack) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StandingBadge(standing = item.subjectSummary.standing)
                if (onJoinMeeting != null) {
                    OutlinedButton(
                        onClick = onJoinMeeting,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VideoCall,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Join Meeting",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }

            AttendanceStatusPills(
                selectedStatus = item.record?.status,
                onSelectStatus = onSelectStatus,
                onClearStatus = onClearStatus,
            )
        }
    }
}

@Composable
private fun TodayExtraClassCard(
    item: TodayExtraClassItem,
    onSelectStatus: (AttendanceStatus) -> Unit,
    onDelete: () -> Unit,
) {
    val record = item.record
    val subject = item.subject

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(6.dp)
                        .height(40.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(subject.colorArgb)),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${subject.name} (Extra)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val subtitle = buildString {
                        append("${AttendXFormatters.componentLabel(record.componentType)} · ${record.unitsSnapshot}u")
                        record.note?.let { append(" · $it") }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete extra class",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }

            StandingBadge(standing = item.subjectSummary.standing)

            AttendanceStatusPills(
                selectedStatus = record.status,
                onSelectStatus = onSelectStatus,
                onClearStatus = onDelete,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CatchUpBottomSheet(
    items: List<UnmarkedPastOccurrenceItem>,
    onDismiss: () -> Unit,
    onMark: (UnmarkedPastOccurrenceItem, AttendanceStatus) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Unmarked Past Classes (${items.size})",
                style = MaterialTheme.typography.titleLarge,
            )
            if (items.isEmpty()) {
                Text(
                    text = "You're all caught up!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    items(
                        items = items,
                        key = { "${it.slot.id}_${it.epochDay}" },
                    ) { item ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "${AttendXFormatters.formatWeekdayDate(item.epochDay)} · ${item.subject.name}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${AttendXFormatters.componentLabel(item.slot.componentType)} · ${item.slot.units}u · ${
                                        AttendXFormatters.formatTimeRange(
                                            item.slot.startTimeMinutes,
                                            item.slot.endTimeMinutes,
                                        )
                                    }",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                AttendanceStatusPills(
                                    selectedStatus = null,
                                    onSelectStatus = { status -> onMark(item, status) },
                                    onClearStatus = {},
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
