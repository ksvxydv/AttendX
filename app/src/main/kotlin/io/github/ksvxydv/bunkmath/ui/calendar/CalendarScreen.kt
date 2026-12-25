package io.github.ksvxydv.bunkmath.ui.calendar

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.ksvxydv.bunkmath.ui.components.BunkMathDatePickerDialog
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.ui.components.BunkMathAlertDialog
import io.github.ksvxydv.bunkmath.ui.components.BunkMathDatePickerDialog
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import io.github.ksvxydv.bunkmath.ui.components.AttendanceStatusPills
import io.github.ksvxydv.bunkmath.ui.components.ComponentShortBadge
import io.github.ksvxydv.bunkmath.ui.components.DatePickerField
import io.github.ksvxydv.bunkmath.ui.components.ExtraClassBottomSheet
import io.github.ksvxydv.bunkmath.ui.components.StripeCard
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmButton
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmState
import io.github.ksvxydv.bunkmath.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.bunkmath.ui.components.motion.rubberBandOverscroll
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import kotlinx.coroutines.delay
import java.time.YearMonth

/** Calendar History screen for date-level attendance editing, holidays, and day cancellations. */
@Composable
fun CalendarScreen(
    modifier: Modifier = Modifier,
    viewModel: CalendarViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showAddHolidayDialog by rememberSaveable { mutableStateOf(false) }
    var showExtraClassSheet by rememberSaveable { mutableStateOf(false) }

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
                duration = androidx.compose.material3.SnackbarDuration.Long,
            )
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                viewModel.undoCancelDay(event.snapshot)
            }
        }
    }

    if (uiState.isLoading) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .rubberBandOverscroll(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
        item(key = "calendar_grid") {
            MonthCalendarCard(
                month = uiState.displayedMonth,
                todayEpochDay = uiState.todayEpochDay,
                selectedEpochDay = uiState.selectedEpochDay,
                dayTones = uiState.dayTones,
                onPreviousMonth = viewModel::previousMonth,
                onNextMonth = viewModel::nextMonth,
                onJumpToToday = viewModel::jumpToToday,
                onSelectDate = viewModel::selectDate,
            )
        }

        item(key = "selected_day_header") {
            SelectedDayHeader(
                selectedEpochDay = uiState.selectedEpochDay,
                selectedHoliday = uiState.selectedHoliday,
                canMarkWholeDayCancelled = uiState.canMarkWholeDayCancelled,
                canAddExtra = uiState.activeSubjects.isNotEmpty(),
                onMarkDayCancelled = viewModel::requestMarkWholeDayCancelled,
                onAddExtra = { showExtraClassSheet = true },
            )
        }

        if (uiState.selectedScheduledItems.isEmpty() && uiState.selectedExtraItems.isEmpty()) {
            item(key = "empty_day") {
                StripeCard {
                    Text(
                        text = if (uiState.selectedHoliday != null) {
                            "Holiday (${uiState.selectedHoliday?.label}) — no regular classes scheduled."
                        } else {
                            "No classes scheduled on this date."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = BunkMathThemeTokens.colors.muted,
                    )
                }
            }
        } else {
            items(
                items = uiState.selectedScheduledItems,
                key = { "sched_${it.slot.id}_${uiState.selectedEpochDay}" },
            ) { item ->
                CalendarOccurrenceCard(
                    subjectName = item.subject.name,
                    subjectColorArgb = item.subject.colorArgb,
                    componentType = item.slot.componentType,
                    count = item.slot.units,
                    subtitle = BunkMathFormatters.formatTimeRange(
                        item.slot.startTimeMinutes,
                        item.slot.endTimeMinutes,
                    ),
                    selectedStatus = item.record?.status,
                    onSelectStatus = { status -> viewModel.markSlot(item.slot, status) },
                    onClearStatus = { viewModel.unmarkSlot(item.slot.id) },
                    onDeleteExtra = null,
                )
            }

            items(
                items = uiState.selectedExtraItems,
                key = { "extra_${it.record.id}" },
            ) { item ->
                CalendarOccurrenceCard(
                    subjectName = "${item.subject.name} (Extra)",
                    subjectColorArgb = item.subject.colorArgb,
                    componentType = item.record.componentType,
                    count = item.record.unitsSnapshot,
                    subtitle = item.record.note.orEmpty(),
                    selectedStatus = item.record.status,
                    onSelectStatus = { status ->
                        viewModel.updateExtraClassStatus(item.record, status)
                    },
                    onClearStatus = { viewModel.deleteExtraClass(item.record.id) },
                    onDeleteExtra = { viewModel.deleteExtraClass(item.record.id) },
                )
            }
        }

        item(key = "holidays_section") {
            HolidayRangesSection(
                holidays = uiState.holidays,
                onAddHoliday = { showAddHolidayDialog = true },
                onDeleteHoliday = viewModel::deleteHoliday,
            )
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
        }
    }

    if (showAddHolidayDialog) {
        AddHolidayDialog(
            initialEpochDay = uiState.selectedEpochDay,
            onDismiss = { showAddHolidayDialog = false },
            onSave = { label, start, end ->
                viewModel.upsertHoliday(label, start, end)
            },
        )
    }

    uiState.pendingCancelDayConfirmation?.let { confirmation ->
        val markedLabel = if (confirmation.existingMarkedCount == 1) "class already has" else "classes already have"
        BunkMathAlertDialog(
            onDismissRequest = viewModel::dismissCancelDayConfirmation,
            title = { Text("Cancel classes on ${BunkMathFormatters.formatEpochDay(confirmation.dateEpochDay)}?") },
            text = {
                Text(
                    buildString {
                        append("${confirmation.existingMarkedCount} $markedLabel recorded attendance.")
                        if (confirmation.unmarkedCount > 0) {
                            append(" Cancel only the ${confirmation.unmarkedCount} unmarked class(es), or overwrite all ${confirmation.totalScheduledCount} scheduled classes?")
                        } else {
                            append(" Overwrite all ${confirmation.totalScheduledCount} existing marks as Cancelled?")
                        }
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.markWholeDayCancelled(overwriteExisting = true) },
                ) {
                    Text("Cancel All")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (confirmation.unmarkedCount > 0) {
                        TextButton(
                            onClick = { viewModel.markWholeDayCancelled(overwriteExisting = false) },
                        ) {
                            Text("Unmarked Only")
                        }
                    }
                    TextButton(onClick = viewModel::dismissCancelDayConfirmation) {
                        Text("Keep")
                    }
                }
            },
        )
    }

    if (showExtraClassSheet) {
        ExtraClassBottomSheet(
            subjects = uiState.activeSubjects,
            epochDay = uiState.selectedEpochDay,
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthCalendarCard(
    month: YearMonth,
    todayEpochDay: Long,
    selectedEpochDay: Long,
    dayTones: Map<Long, CalendarDayTone>,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onJumpToToday: () -> Unit,
    onSelectDate: (Long) -> Unit,
) {
    val firstDayOfMonth = month.atDay(1)
    val leadingEmptyCells = firstDayOfMonth.dayOfWeek.value - 1
    val daysInMonth = month.lengthOfMonth()
    val totalCells = leadingEmptyCells + daysInMonth
    val rows = (totalCells + 6) / 7
    val statusColors = BunkMathThemeTokens.statusColors
    val extColors = BunkMathThemeTokens.colors

    StripeCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onPreviousMonth) {
                    Icon(
                        imageVector = BunkMathIcons.ChevronLeft,
                        contentDescription = "Previous month",
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = BunkMathFormatters.formatYearMonth(month),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    TextButton(
                        onClick = onJumpToToday,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = "Today",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (extColors.isDark) extColors.cyanHighlight else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                IconButton(onClick = onNextMonth) {
                    Icon(
                        imageVector = BunkMathIcons.ChevronRight,
                        contentDescription = "Next month",
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                (1..7).forEach { dayOfWeek ->
                    Text(
                        text = BunkMathFormatters.formatDayOfWeekShort(dayOfWeek),
                        style = MaterialTheme.typography.labelSmall,
                        color = extColors.muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in 0 until rows) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for (col in 0 until 7) {
                            val cellIndex = row * 7 + col
                            val dayNumber = cellIndex - leadingEmptyCells + 1
                            if (dayNumber !in 1..daysInMonth) {
                                Spacer(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f),
                                )
                            } else {
                                val epochDay = month.atDay(dayNumber).toEpochDay()
                                val isSelected = epochDay == selectedEpochDay
                                val isToday = epochDay == todayEpochDay
                                val tone = dayTones[epochDay] ?: CalendarDayTone.NONE

                                CalendarDayCell(
                                    dayNumber = dayNumber,
                                    isSelected = isSelected,
                                    isToday = isToday,
                                    tone = tone,
                                    onClick = { onSelectDate(epochDay) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LegendDot(color = statusColors.presentAccent, label = "Attended")
                LegendDot(color = statusColors.absentAccent, label = "Absent")
                LegendDot(color = statusColors.cancelledDot, label = "Cancelled")
                LegendDot(color = extColors.violetHighlight, label = "Holiday")
                LegendDot(color = statusColors.unmarkedDot, label = "Scheduled")
            }
        }
    }
}

internal data class CalendarDayCellVisuals(
    val isFilledBlock: Boolean,
    val containerColor: Color,
    val contentColor: Color,
    val dotColor: Color,
    val borderStroke: BorderStroke?,
)

internal fun resolveCalendarDayCellVisuals(
    isSelected: Boolean,
    isToday: Boolean,
    tone: CalendarDayTone,
    statusColors: io.github.ksvxydv.bunkmath.ui.theme.BunkMathStatusColors,
    extColors: io.github.ksvxydv.bunkmath.ui.theme.BunkMathExtendedColors,
    primaryColor: Color,
    primaryContainerColor: Color,
    onPrimaryContainerColor: Color,
    onSurfaceColor: Color,
): CalendarDayCellVisuals {
    val isFilledBlock = tone == CalendarDayTone.ALL_ATTENDED ||
        tone == CalendarDayTone.HAS_ABSENT ||
        tone == CalendarDayTone.CANCELLED

    val containerColor = when (tone) {
        CalendarDayTone.ALL_ATTENDED -> statusColors.presentFill
        CalendarDayTone.HAS_ABSENT -> statusColors.absentFill
        CalendarDayTone.CANCELLED -> statusColors.cancelledFill
        CalendarDayTone.HOLIDAY -> if (extColors.isDark) {
            Color(0x338B7BFF)
        } else {
            primaryContainerColor
        }
        CalendarDayTone.UNMARKED,
        CalendarDayTone.NONE,
        -> Color.Transparent
    }
    val contentColor = when {
        isFilledBlock -> Color.White
        tone == CalendarDayTone.HOLIDAY -> if (extColors.isDark) Color(0xFFDDD6FE) else onPrimaryContainerColor
        else -> onSurfaceColor
    }
    val dotColor = when {
        isFilledBlock -> Color.White.copy(alpha = 0.9f)
        tone == CalendarDayTone.HOLIDAY -> extColors.violetHighlight
        tone == CalendarDayTone.UNMARKED -> statusColors.unmarkedDot
        else -> Color.Transparent
    }

    val borderStroke = when {
        isSelected -> BorderStroke(
            width = 2.dp,
            color = primaryColor,
        )
        isToday -> BorderStroke(1.5.dp, if (extColors.isDark) extColors.violetHighlight else primaryColor)
        tone == CalendarDayTone.UNMARKED -> BorderStroke(1.dp, extColors.border)
        else -> null
    }

    return CalendarDayCellVisuals(
        isFilledBlock = isFilledBlock,
        containerColor = containerColor,
        contentColor = contentColor,
        dotColor = dotColor,
        borderStroke = borderStroke,
    )
}

@Composable
private fun CalendarDayCell(
    dayNumber: Int,
    isSelected: Boolean,
    isToday: Boolean,
    tone: CalendarDayTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visuals = resolveCalendarDayCellVisuals(
        isSelected = isSelected,
        isToday = isToday,
        tone = tone,
        statusColors = BunkMathThemeTokens.statusColors,
        extColors = BunkMathThemeTokens.colors,
        primaryColor = MaterialTheme.colorScheme.primary,
        primaryContainerColor = MaterialTheme.colorScheme.primaryContainer,
        onPrimaryContainerColor = MaterialTheme.colorScheme.onPrimaryContainer,
        onSurfaceColor = MaterialTheme.colorScheme.onSurface,
    )

    Surface(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = visuals.containerColor,
        contentColor = visuals.contentColor,
        border = visuals.borderStroke,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "$dayNumber",
                style = BunkMathMetricText.Code,
                fontWeight = if (isSelected || isToday || visuals.isFilledBlock) FontWeight.SemiBold else FontWeight.Medium,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(visuals.dotColor),
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier.padding(horizontal = 4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = BunkMathThemeTokens.colors.muted,
        )
    }
}

@Composable
private fun SelectedDayHeader(
    selectedEpochDay: Long,
    selectedHoliday: Holiday?,
    canMarkWholeDayCancelled: Boolean,
    canAddExtra: Boolean,
    onMarkDayCancelled: () -> Unit,
    onAddExtra: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = BunkMathFormatters.formatWeekdayDate(selectedEpochDay),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                selectedHoliday?.let { holiday ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = BunkMathIcons.Holiday,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Holiday: ${holiday.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            if (canAddExtra) {
                TextButton(
                    onClick = onAddExtra,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    val accent = if (BunkMathThemeTokens.colors.isDark) {
                        BunkMathThemeTokens.colors.cyanHighlight
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                    Icon(
                        imageVector = BunkMathIcons.AddExtraClass,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Extra", style = MaterialTheme.typography.labelMedium, color = accent)
                }
            }
        }

        if (canMarkWholeDayCancelled) {
            OutlinedButton(
                onClick = onMarkDayCancelled,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, BunkMathThemeTokens.colors.border),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp),
            ) {
                Icon(
                    imageVector = BunkMathIcons.CancelDay,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Mark Whole Day Cancelled",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun CalendarOccurrenceCard(
    subjectName: String,
    subjectColorArgb: Long,
    componentType: ComponentType,
    count: Int,
    subtitle: String,
    selectedStatus: AttendanceStatus?,
    onSelectStatus: (AttendanceStatus) -> Unit,
    onClearStatus: () -> Unit,
    onDeleteExtra: (() -> Unit)?,
) {
    StripeCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(36.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(subjectColorArgb)),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = subjectName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ComponentShortBadge(componentType = componentType, count = count)
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = BunkMathThemeTokens.colors.muted,
                            )
                        }
                    }
                }
                if (onDeleteExtra != null) {
                    IconButton(onClick = onDeleteExtra) {
                        Icon(
                            imageVector = BunkMathIcons.Delete,
                            contentDescription = "Delete extra class",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            AttendanceStatusPills(
                selectedStatus = selectedStatus,
                onSelectStatus = onSelectStatus,
                onClearStatus = onClearStatus,
            )
        }
    }
}

@Composable
private fun HolidayRangesSection(
    holidays: List<Holiday>,
    onAddHoliday: () -> Unit,
    onDeleteHoliday: (String) -> Unit,
) {
    StripeCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Holiday Ranges",
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(
                    onClick = onAddHoliday,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(
                        imageVector = BunkMathIcons.Plus,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add Holiday", style = MaterialTheme.typography.labelMedium)
                }
            }

            if (holidays.isEmpty()) {
                Text(
                    text = "No holidays added yet. Holidays automatically exclude scheduled classes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = BunkMathThemeTokens.colors.muted,
                )
            } else {
                holidays.forEach { holiday ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = holiday.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Normal,
                            )
                            val dateRange = if (holiday.startDateEpochDay == holiday.endDateEpochDay) {
                                BunkMathFormatters.formatEpochDay(holiday.startDateEpochDay)
                            } else {
                                "${BunkMathFormatters.formatEpochDay(holiday.startDateEpochDay)} – ${BunkMathFormatters.formatEpochDay(holiday.endDateEpochDay)}"
                            }
                            Text(
                                text = dateRange,
                                style = MaterialTheme.typography.bodySmall,
                                color = BunkMathThemeTokens.colors.muted,
                            )
                        }
                        IconButton(onClick = { onDeleteHoliday(holiday.id) }) {
                            Icon(
                                imageVector = BunkMathIcons.Delete,
                                contentDescription = "Delete holiday",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddHolidayDialog(
    initialEpochDay: Long,
    onDismiss: () -> Unit,
    onSave: (label: String, startEpochDay: Long, endEpochDay: Long) -> Unit,
) {
    var label by rememberSaveable { mutableStateOf("") }
    var startEpochDay by rememberSaveable { mutableLongStateOf(initialEpochDay) }
    var endEpochDay by rememberSaveable { mutableLongStateOf(initialEpochDay) }
    var pickingStart by rememberSaveable { mutableStateOf(false) }
    var pickingEnd by rememberSaveable { mutableStateOf(false) }
    var attempted by rememberSaveable { mutableStateOf(false) }
    var saveState by remember { mutableStateOf(PulseConfirmState.IDLE) }
    val reducedMotion = rememberReducedMotion()

    LaunchedEffect(saveState) {
        if (saveState == PulseConfirmState.CONFIRMED) {
            delay(if (reducedMotion) 140L else 420L)
            onDismiss()
        }
    }

    val labelError = attempted && label.trim().isEmpty()
    val rangeError = endEpochDay < startEpochDay

    BunkMathAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Holiday Range") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    shape = RoundedCornerShape(8.dp),
                    label = { Text("Holiday Label") },
                    placeholder = { Text("e.g., Mid-Term Break") },
                    singleLine = true,
                    isError = labelError,
                    supportingText = if (labelError) {
                        { Text("Enter a label") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DatePickerField(
                        label = "From",
                        epochDay = startEpochDay,
                        onClick = { pickingStart = true },
                        modifier = Modifier.weight(1f),
                    )
                    DatePickerField(
                        label = "To",
                        epochDay = endEpochDay,
                        onClick = { pickingEnd = true },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (rangeError) {
                    Text(
                        text = "End date must be on or after start date.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            PulseConfirmButton(
                text = "Save",
                confirmedText = "Saved",
                state = saveState,
                onClick = {
                    attempted = true
                    if (label.trim().isNotEmpty() && !rangeError) {
                        onSave(label.trim(), startEpochDay, endEpochDay)
                        saveState = PulseConfirmState.CONFIRMED
                    }
                },
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text("Cancel")
            }
        },
    )

    if (pickingStart) {
        BunkMathDatePickerDialog(
            initialEpochDay = startEpochDay,
            onDismiss = { pickingStart = false },
            onDateSelected = { picked ->
                startEpochDay = picked
                if (endEpochDay < picked) {
                    endEpochDay = picked
                }
                pickingStart = false
            },
        )
    }

    if (pickingEnd) {
        BunkMathDatePickerDialog(
            initialEpochDay = endEpochDay,
            onDismiss = { pickingEnd = false },
            onDateSelected = { picked ->
                endEpochDay = picked
                pickingEnd = false
            },
        )
    }
}
