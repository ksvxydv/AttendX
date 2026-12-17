package io.github.ksvxydv.attendx.ui.calendar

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
import io.github.ksvxydv.attendx.ui.components.AttendXDatePickerDialog
import io.github.ksvxydv.attendx.ui.components.AttendXIcons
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
import io.github.ksvxydv.attendx.domain.model.AttendanceStatus
import io.github.ksvxydv.attendx.domain.model.ComponentType
import io.github.ksvxydv.attendx.domain.model.Holiday
import io.github.ksvxydv.attendx.ui.components.AttendXAlertDialog
import io.github.ksvxydv.attendx.ui.components.AttendXDatePickerDialog
import io.github.ksvxydv.attendx.ui.components.AttendXFormatters
import io.github.ksvxydv.attendx.ui.components.AttendanceStatusPills
import io.github.ksvxydv.attendx.ui.components.ComponentShortBadge
import io.github.ksvxydv.attendx.ui.components.DatePickerField
import io.github.ksvxydv.attendx.ui.components.ExtraClassBottomSheet
import io.github.ksvxydv.attendx.ui.components.StripeCard
import io.github.ksvxydv.attendx.ui.components.motion.PulseConfirmButton
import io.github.ksvxydv.attendx.ui.components.motion.PulseConfirmState
import io.github.ksvxydv.attendx.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.attendx.ui.components.motion.rubberBandOverscroll
import io.github.ksvxydv.attendx.ui.theme.AttendXMetricText
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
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
    var showAddHolidayDialog by remember { mutableStateOf(false) }
    var showExtraClassSheet by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.errorEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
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
                onMarkDayCancelled = viewModel::markWholeDayCancelled,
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
                        color = AttendXThemeTokens.colors.muted,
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
                    subtitle = AttendXFormatters.formatTimeRange(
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
    val statusColors = AttendXThemeTokens.statusColors
    val extColors = AttendXThemeTokens.colors

    StripeCard(contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onPreviousMonth) {
                    Icon(
                        imageVector = AttendXIcons.ChevronLeft,
                        contentDescription = "Previous month",
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = AttendXFormatters.formatYearMonth(month),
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
                        imageVector = AttendXIcons.ChevronRight,
                        contentDescription = "Next month",
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                (1..7).forEach { dayOfWeek ->
                    Text(
                        text = AttendXFormatters.formatDayOfWeekShort(dayOfWeek),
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

@Composable
private fun CalendarDayCell(
    dayNumber: Int,
    isSelected: Boolean,
    isToday: Boolean,
    tone: CalendarDayTone,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColors = AttendXThemeTokens.statusColors
    val extColors = AttendXThemeTokens.colors

    val isFilledBlock = isSelected ||
        tone == CalendarDayTone.ALL_ATTENDED ||
        tone == CalendarDayTone.HAS_ABSENT ||
        tone == CalendarDayTone.CANCELLED

    val containerColor = when {
        isSelected && tone == CalendarDayTone.HAS_ABSENT -> statusColors.absentFill
        isSelected && tone == CalendarDayTone.CANCELLED -> statusColors.cancelledFill
        isSelected -> statusColors.presentFill
        tone == CalendarDayTone.ALL_ATTENDED -> statusColors.presentFill
        tone == CalendarDayTone.HAS_ABSENT -> statusColors.absentFill
        tone == CalendarDayTone.CANCELLED -> statusColors.cancelledFill
        tone == CalendarDayTone.HOLIDAY -> if (extColors.isDark) {
            Color(0x338B7BFF)
        } else {
            MaterialTheme.colorScheme.primaryContainer
        }
        else -> Color.Transparent
    }
    val contentColor = when {
        isFilledBlock -> Color.White
        tone == CalendarDayTone.HOLIDAY -> if (extColors.isDark) Color(0xFFDDD6FE) else MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val dotColor = when {
        isFilledBlock -> when (tone) {
            CalendarDayTone.ALL_ATTENDED -> Color.White.copy(alpha = 0.9f)
            CalendarDayTone.HAS_ABSENT -> Color.White.copy(alpha = 0.9f)
            CalendarDayTone.CANCELLED -> Color.White.copy(alpha = 0.9f)
            CalendarDayTone.UNMARKED -> Color.White.copy(alpha = 0.75f)
            CalendarDayTone.HOLIDAY -> Color.White.copy(alpha = 0.9f)
            CalendarDayTone.NONE -> Color.Transparent
        }
        tone == CalendarDayTone.HOLIDAY -> extColors.violetHighlight
        tone == CalendarDayTone.UNMARKED -> statusColors.unmarkedDot
        else -> Color.Transparent
    }

    val borderStroke = when {
        isSelected -> BorderStroke(
            width = 2.dp,
            color = if (extColors.isDark) extColors.cyanHighlight else MaterialTheme.colorScheme.onSurface,
        )
        isToday -> BorderStroke(1.5.dp, if (extColors.isDark) extColors.violetHighlight else MaterialTheme.colorScheme.primary)
        tone == CalendarDayTone.UNMARKED -> BorderStroke(1.dp, extColors.border)
        else -> null
    }

    Surface(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        contentColor = contentColor,
        border = borderStroke,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "$dayNumber",
                style = AttendXMetricText.Code,
                fontWeight = if (isSelected || isToday || isFilledBlock) FontWeight.SemiBold else FontWeight.Medium,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(dotColor),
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
            color = AttendXThemeTokens.colors.muted,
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
                    text = AttendXFormatters.formatWeekdayDate(selectedEpochDay),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                selectedHoliday?.let { holiday ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = AttendXIcons.Holiday,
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
                    val accent = if (AttendXThemeTokens.colors.isDark) {
                        AttendXThemeTokens.colors.cyanHighlight
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                    Icon(
                        imageVector = AttendXIcons.AddExtraClass,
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
                border = BorderStroke(1.dp, AttendXThemeTokens.colors.border),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp),
            ) {
                Icon(
                    imageVector = AttendXIcons.CancelDay,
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
                                color = AttendXThemeTokens.colors.muted,
                            )
                        }
                    }
                }
                if (onDeleteExtra != null) {
                    IconButton(onClick = onDeleteExtra) {
                        Icon(
                            imageVector = AttendXIcons.Delete,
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
                        imageVector = AttendXIcons.Plus,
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
                    color = AttendXThemeTokens.colors.muted,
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
                                AttendXFormatters.formatEpochDay(holiday.startDateEpochDay)
                            } else {
                                "${AttendXFormatters.formatEpochDay(holiday.startDateEpochDay)} – ${AttendXFormatters.formatEpochDay(holiday.endDateEpochDay)}"
                            }
                            Text(
                                text = dateRange,
                                style = MaterialTheme.typography.bodySmall,
                                color = AttendXThemeTokens.colors.muted,
                            )
                        }
                        IconButton(onClick = { onDeleteHoliday(holiday.id) }) {
                            Icon(
                                imageVector = AttendXIcons.Delete,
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
    var label by remember { mutableStateOf("") }
    var startEpochDay by remember { mutableLongStateOf(initialEpochDay) }
    var endEpochDay by remember { mutableLongStateOf(initialEpochDay) }
    var pickingStart by remember { mutableStateOf(false) }
    var pickingEnd by remember { mutableStateOf(false) }
    var attempted by remember { mutableStateOf(false) }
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

    AttendXAlertDialog(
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
        AttendXDatePickerDialog(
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
        AttendXDatePickerDialog(
            initialEpochDay = endEpochDay,
            onDismiss = { pickingEnd = false },
            onDateSelected = { picked ->
                endEpochDay = picked
                pickingEnd = false
            },
        )
    }
}
