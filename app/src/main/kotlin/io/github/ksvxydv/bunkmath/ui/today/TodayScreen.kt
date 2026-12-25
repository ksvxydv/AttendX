package io.github.ksvxydv.bunkmath.ui.today

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.ksvxydv.bunkmath.ui.components.AttendanceEligibilityBar
import io.github.ksvxydv.bunkmath.ui.components.BunkMathExtendedFloatingActionButton
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.AttendanceStatusPills
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ksvxydv.bunkmath.domain.AttendanceSummary
import io.github.ksvxydv.bunkmath.domain.MeetingUrlParser
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.ui.components.AttendanceEligibilityBar
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import io.github.ksvxydv.bunkmath.ui.components.BunkMathModalBottomSheet
import io.github.ksvxydv.bunkmath.ui.components.AttendanceStatusPills
import io.github.ksvxydv.bunkmath.ui.components.ComponentShortBadge
import io.github.ksvxydv.bunkmath.ui.components.CosmicHeroPanel
import io.github.ksvxydv.bunkmath.ui.components.CosmicOrbitalRing
import io.github.ksvxydv.bunkmath.ui.components.ExtraClassBottomSheet
import io.github.ksvxydv.bunkmath.ui.components.StandingBadge
import io.github.ksvxydv.bunkmath.ui.components.StripeCard
import io.github.ksvxydv.bunkmath.ui.components.motion.MagneticContainer
import io.github.ksvxydv.bunkmath.ui.components.motion.MaskedReveal
import io.github.ksvxydv.bunkmath.ui.components.motion.SkeletonHandoff
import io.github.ksvxydv.bunkmath.ui.components.motion.TodaySkeletonPlaceholder
import io.github.ksvxydv.bunkmath.ui.components.motion.rubberBandOverscroll
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import kotlinx.coroutines.launch

/** Today Dashboard showing cosmic orbital attendance hero, catch-up banner, contextual visuals, and classes. */
@Composable
fun TodayScreen(
    modifier: Modifier = Modifier,
    viewModel: TodayViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    var showExtraClassSheet by rememberSaveable { mutableStateOf(false) }
    var showCatchUpSheet by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.errorEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.undoEvents.collect { event ->
            val result = snackbarHostState.showSnackbar(
                message = event.message,
                actionLabel = "Undo",
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.undoBulkCatchUp(event.snapshot)
            }
        }
    }

    fun openMeetingUrl(rawUrl: String) {
        val safeUrl = MeetingUrlParser.parse(rawUrl) ?: return
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl))
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            coroutineScope.launch {
                snackbarHostState.showSnackbar("No app found to open meeting link.")
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            if (uiState.activeSemester != null && uiState.subjects.isNotEmpty()) {
                MagneticContainer { innerModifier ->
                    BunkMathExtendedFloatingActionButton(
                        onClick = { showExtraClassSheet = true },
                        icon = {
                            Icon(
                                BunkMathIcons.AddExtraClass,
                                contentDescription = null,
                                modifier = innerModifier,
                            )
                        },
                        text = {
                            Text(
                                "Extra Class",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = innerModifier,
                            )
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
        SkeletonHandoff(
            isLoading = uiState.isLoading,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            skeleton = { TodaySkeletonPlaceholder() },
        ) {
            val hasClassesToday = uiState.todaySlots.isNotEmpty() || uiState.todayExtraClasses.isNotEmpty()
            val allScheduledMarked = uiState.todaySlots.all { it.record != null }
            val todayStatuses = uiState.todaySlots.mapNotNull { it.record?.status } +
                uiState.todayExtraClasses.map { it.record.status }

            val contextualIllustration = when {
                !hasClassesToday -> TodayIllustrationState.NO_CLASSES
                allScheduledMarked && todayStatuses.isNotEmpty() &&
                    todayStatuses.all { it == AttendanceStatus.CANCELLED } ->
                    TodayIllustrationState.ALL_CANCELLED
                allScheduledMarked && todayStatuses.isNotEmpty() &&
                    todayStatuses.none { it == AttendanceStatus.ABSENT } &&
                    todayStatuses.any {
                        it == AttendanceStatus.PRESENT || it == AttendanceStatus.EXCUSED
                    } -> TodayIllustrationState.ALL_ATTENDED
                allScheduledMarked && todayStatuses.isNotEmpty() &&
                    todayStatuses.none {
                        it == AttendanceStatus.PRESENT || it == AttendanceStatus.EXCUSED
                    } &&
                    todayStatuses.any { it == AttendanceStatus.ABSENT } ->
                    TodayIllustrationState.ALL_MISSED
                else -> null
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .rubberBandOverscroll(),
                contentPadding = PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
            item(key = "overall_ring") {
                MaskedReveal(replayKey = "today_hero") {
                    OverallSummaryHeroCard(
                        todayEpochDay = uiState.todayEpochDay,
                        summary = uiState.overallSummary,
                        ringProgressFraction = uiState.ringProgressFraction,
                    )
                }
            }

            if (uiState.unmarkedPastItems.isNotEmpty()) {
                item(key = "catch_up_banner") {
                    MaskedReveal(replayKey = "today_catchup") {
                        CatchUpBannerCard(
                            count = uiState.unmarkedPastItems.size,
                            onClick = { showCatchUpSheet = true },
                        )
                    }
                }
            }

            uiState.todayHoliday?.let { holiday ->
                item(key = "holiday_banner") {
                    val extColors = BunkMathThemeTokens.colors
                    val statusColors = BunkMathThemeTokens.statusColors
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = statusColors.cancelledSoftContainer,
                        contentColor = statusColors.onCancelledSoft,
                        border = BorderStroke(1.dp, extColors.cyanHighlight.copy(alpha = 0.3f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(BunkMathIcons.Holiday, contentDescription = null)
                            Column {
                                Text(
                                    text = "Holiday: ${holiday.label}",
                                    style = MaterialTheme.typography.titleSmall,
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = "Today's Schedule",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (hasClassesToday) {
                        val totalToday = uiState.todaySlots.size + uiState.todayExtraClasses.size
                        Text(
                            text = "$totalToday ${if (totalToday == 1) "session" else "sessions"}",
                            style = BunkMathMetricText.Code,
                            color = BunkMathThemeTokens.colors.muted,
                        )
                    }
                }
            }

            if (contextualIllustration != null) {
                item(key = "today_contextual_illustration") {
                    val subtitleOverride = when {
                        contextualIllustration == TodayIllustrationState.NO_CLASSES && uiState.subjects.isEmpty() ->
                            "Add subjects and timetable slots to see your daily classes."
                        contextualIllustration == TodayIllustrationState.NO_CLASSES && uiState.todayHoliday != null ->
                            "Enjoy your holiday! Use Extra Class for makeup sessions."
                        else -> null
                    }
                    TodayContextualIllustrationCard(
                        state = contextualIllustration,
                        subtitleOverride = subtitleOverride,
                    )
                }
            }

            if (hasClassesToday) {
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
                        onJoinMeeting = MeetingUrlParser.parse(item.subject.meetingUrl)?.let { url ->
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
            onMarkDay = { epochDay, status ->
                viewModel.markDayGroupStatus(epochDay, status)
                // Dismiss so the inline Undo Snackbar is immediately visible and actionable.
                showCatchUpSheet = false
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OverallSummaryHeroCard(
    todayEpochDay: Long,
    summary: AttendanceSummary,
    ringProgressFraction: Float,
) {
    val extColors = BunkMathThemeTokens.colors

    CosmicHeroPanel {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                CosmicOrbitalRing(
                    percentageText = BunkMathFormatters.formatPercentFromHundredths(summary.percentageHundredths),
                    progressFraction = ringProgressFraction,
                    isOnTrack = summary.isOnTrack,
                    targetPercent = summary.targetPercent,
                    ringSize = 112.dp,
                    textStyle = BunkMathMetricText.Title,
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Text(
                        text = BunkMathFormatters.formatWeekdayDate(todayEpochDay),
                        style = MaterialTheme.typography.labelSmall,
                        color = extColors.heroMuted,
                    )
                    Text(
                        text = "${summary.presentUnits} / ${summary.totalCountedUnits} classes attended",
                        style = MaterialTheme.typography.titleMedium,
                        color = extColors.heroContent,
                    )
                    Text(
                        text = buildString {
                            append("${summary.presentUnits} attended · ${summary.absentUnits} missed")
                            if (summary.excusedUnits > 0L) {
                                append(" · ${summary.excusedUnits} excused")
                            }
                        },
                        style = BunkMathMetricText.Code,
                        color = extColors.heroMuted,
                    )
                    AttendanceEligibilityBar(
                        progressFraction = ringProgressFraction,
                        targetPercent = summary.targetPercent,
                        isOnTrack = summary.isOnTrack,
                        onDarkSurface = extColors.isDark,
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                StandingBadge(
                    standing = summary.standing,
                    onDarkHero = extColors.isDark,
                )
                Text(
                    text = "Target ${summary.targetPercent}%",
                    style = BunkMathMetricText.Code,
                    color = extColors.heroMuted,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun CatchUpBannerCard(
    count: Int,
    onClick: () -> Unit,
) {
    val statusColors = BunkMathThemeTokens.statusColors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = statusColors.absentSoftContainer,
        contentColor = statusColors.onAbsentSoft,
        border = BorderStroke(1.dp, statusColors.absentAccent.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = BunkMathIcons.SignalPulse,
                contentDescription = null,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$count unmarked past ${if (count == 1) "class" else "classes"}",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "Tap to catch up and keep your stats accurate.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text(
                text = "Review",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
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
    val extColors = BunkMathThemeTokens.colors
    val statusColors = BunkMathThemeTokens.statusColors
    val subjectFraction = (item.subjectSummary.percentageHundredths ?: 0) / 10_000f

    StripeCard {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(44.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(subject.colorArgb)),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = subject.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ComponentShortBadge(
                            componentType = slot.componentType,
                            count = slot.units,
                        )
                        val timeAndRoom = buildList {
                            add(BunkMathFormatters.formatTimeRange(slot.startTimeMinutes, slot.endTimeMinutes))
                            slot.roomNumber?.let { add(it) }
                        }.joinToString(" · ")
                        Text(
                            text = timeAndRoom,
                            style = BunkMathMetricText.Code,
                            color = extColors.muted,
                        )
                    }
                }
                Text(
                    text = BunkMathFormatters.formatPercentFromHundredths(item.subjectSummary.percentageHundredths),
                    style = BunkMathMetricText.Title,
                    color = if (item.subjectSummary.isOnTrack) {
                        statusColors.onPresentSoft
                    } else {
                        statusColors.onAbsentSoft
                    },
                )
            }

            if (item.subjectSummary.totalCountedUnits > 0L) {
                AttendanceEligibilityBar(
                    progressFraction = subjectFraction,
                    targetPercent = item.subjectSummary.targetPercent,
                    isOnTrack = item.subjectSummary.isOnTrack,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StandingBadge(standing = item.subjectSummary.standing)
                if (onJoinMeeting != null) {
                    MagneticContainer { innerModifier ->
                        OutlinedButton(
                            onClick = onJoinMeeting,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, extColors.border),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Row(
                                modifier = innerModifier,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = BunkMathIcons.JoinMeeting,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Join Meeting",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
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
    val extColors = BunkMathThemeTokens.colors

    StripeCard {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(40.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(subject.colorArgb)),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "${subject.name} (Extra)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ComponentShortBadge(
                            componentType = record.componentType,
                            count = record.unitsSnapshot,
                        )
                        record.note?.let { note ->
                            Text(
                                text = note,
                                style = MaterialTheme.typography.bodySmall,
                                color = extColors.muted,
                            )
                        }
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = BunkMathIcons.Delete,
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

@Composable
private fun CatchUpBottomSheet(
    items: List<UnmarkedPastOccurrenceItem>,
    onDismiss: () -> Unit,
    onMark: (UnmarkedPastOccurrenceItem, AttendanceStatus) -> Unit,
    onMarkDay: (Long, AttendanceStatus) -> Unit,
) {
    val extColors = BunkMathThemeTokens.colors
    val groupedByDay = remember(items) {
        items.groupBy { it.epochDay }
    }

    BunkMathModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Unmarked Past Classes (${items.size})",
                style = MaterialTheme.typography.headlineMedium,
            )
            if (items.isEmpty()) {
                Text(
                    text = "You're all caught up!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = extColors.muted,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    groupedByDay.forEach { (epochDay, dayItems) ->
                        item(key = "day_header_$epochDay") {
                            var menuExpanded by remember { mutableStateOf(false) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${BunkMathFormatters.formatWeekdayDate(epochDay)} (${dayItems.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Box {
                                    TextButton(onClick = { menuExpanded = true }) {
                                        Text(
                                            text = "Mark All",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (extColors.isDark) {
                                                extColors.cyanHighlight
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = menuExpanded,
                                        onDismissRequest = { menuExpanded = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Mark day Present") },
                                            onClick = {
                                                menuExpanded = false
                                                onMarkDay(epochDay, AttendanceStatus.PRESENT)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Mark day Absent") },
                                            onClick = {
                                                menuExpanded = false
                                                onMarkDay(epochDay, AttendanceStatus.ABSENT)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Mark day Cancelled") },
                                            onClick = {
                                                menuExpanded = false
                                                onMarkDay(epochDay, AttendanceStatus.CANCELLED)
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        items(
                            items = dayItems,
                            key = { "${it.slot.id}_${it.epochDay}" },
                        ) { item ->
                            StripeCard(contentPadding = PaddingValues(16.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = item.subject.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        ComponentShortBadge(
                                            componentType = item.slot.componentType,
                                            count = item.slot.units,
                                        )
                                        Text(
                                            text = BunkMathFormatters.formatTimeRange(
                                                item.slot.startTimeMinutes,
                                                item.slot.endTimeMinutes,
                                            ),
                                            style = BunkMathMetricText.Code,
                                            color = extColors.muted,
                                        )
                                    }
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
}
