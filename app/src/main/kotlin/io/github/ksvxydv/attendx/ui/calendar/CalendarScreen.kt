package io.github.ksvxydv.attendx.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BeachAccess
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import io.github.ksvxydv.attendx.domain.model.Holiday
import io.github.ksvxydv.attendx.ui.components.AttendXDatePickerDialog
import io.github.ksvxydv.attendx.ui.components.AttendXFormatters
import io.github.ksvxydv.attendx.ui.components.AttendanceStatusPills
import io.github.ksvxydv.attendx.ui.components.DatePickerField
import io.github.ksvxydv.attendx.ui.components.ExtraClassBottomSheet
import java.time.YearMonth

/** Calendar History screen for date-level attendance editing, holidays, and day cancellations. */
@Composable
fun CalendarScreen(
    modifier: Modifier = Modifier,
    viewModel: CalendarViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showAddHolidayDialog by remember { mutableStateOf(false) }
    var showExtraClassSheet by remember { mutableStateOf(false) }

    if (uiState.isLoading) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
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
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Text(
                        text = if (uiState.selectedHoliday != null) {
                            "Holiday (${uiState.selectedHoliday?.label}) — no regular classes scheduled."
                        } else {
                            "No classes scheduled on this date."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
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
                    subtitle = "${AttendXFormatters.componentLabel(item.slot.componentType)} · ${item.slot.units}u · ${
                        AttendXFormatters.formatTimeRange(
                            item.slot.startTimeMinutes,
                            item.slot.endTimeMinutes,
                        )
                    }",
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
                    subtitle = buildString {
                        append("${AttendXFormatters.componentLabel(item.record.componentType)} · ${item.record.unitsSnapshot}u")
                        item.record.note?.let { append(" · $it") }
                    },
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

    if (showAddHolidayDialog) {
        AddHolidayDialog(
            initialEpochDay = uiState.selectedEpochDay,
            onDismiss = { showAddHolidayDialog = false },
            onSave = { label, start, end ->
                viewModel.upsertHoliday(label, start, end)
                showAddHolidayDialog = false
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
                showExtraClassSheet = false
            },
        )
    }
}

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onPreviousMonth) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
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
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(onClick = onJumpToToday) {
                        Text("Today")
                    }
                }
                IconButton(onClick = onNextMonth) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = "Next month",
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                (1..7).forEach { dayOfWeek ->
                    Text(
                        text = AttendXFormatters.formatDayOfWeekShort(dayOfWeek),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                LegendDot(color = MaterialTheme.colorScheme.primary, label = "Attended")
                LegendDot(color = MaterialTheme.colorScheme.error, label = "Absent")
                LegendDot(color = MaterialTheme.colorScheme.tertiary, label = "Holiday")
                LegendDot(color = MaterialTheme.colorScheme.outline, label = "Scheduled")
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
    val containerColor = when {
        isSelected -> MaterialTheme.colorScheme.primaryContainer
        tone == CalendarDayTone.HOLIDAY -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
        else -> Color.Transparent
    }
    val contentColor = when {
        isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
        tone == CalendarDayTone.HOLIDAY -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val dotColor = when (tone) {
        CalendarDayTone.ALL_ATTENDED -> MaterialTheme.colorScheme.primary
        CalendarDayTone.HAS_ABSENT -> MaterialTheme.colorScheme.error
        CalendarDayTone.HOLIDAY -> MaterialTheme.colorScheme.tertiary
        CalendarDayTone.CANCELLED -> MaterialTheme.colorScheme.outlineVariant
        CalendarDayTone.UNMARKED -> MaterialTheme.colorScheme.outline
        CalendarDayTone.NONE -> Color.Transparent
    }

    Surface(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        contentColor = contentColor,
        border = if (isToday && !isSelected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "$dayNumber",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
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
        horizontalArrangement = Arrangement.spacedBy(4.dp),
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
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                selectedHoliday?.let { holiday ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BeachAccess,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Holiday: ${holiday.label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }
            if (canAddExtra) {
                TextButton(onClick = onAddExtra) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Extra")
                }
            }
        }

        if (canMarkWholeDayCancelled) {
            OutlinedButton(
                onClick = onMarkDayCancelled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Cancel,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Mark Whole Day Cancelled")
            }
        }
    }
}

@Composable
private fun CalendarOccurrenceCard(
    subjectName: String,
    subjectColorArgb: Long,
    subtitle: String,
    selectedStatus: io.github.ksvxydv.attendx.domain.model.AttendanceStatus?,
    onSelectStatus: (io.github.ksvxydv.attendx.domain.model.AttendanceStatus) -> Unit,
    onClearStatus: () -> Unit,
    onDeleteExtra: (() -> Unit)?,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(6.dp)
                        .height(36.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(subjectColorArgb)),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = subjectName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onDeleteExtra != null) {
                    IconButton(onClick = onDeleteExtra) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Holiday Ranges",
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(onClick = onAddHoliday) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add Holiday")
                }
            }

            if (holidays.isEmpty()) {
                Text(
                    text = "No holidays added yet. Holidays automatically exclude scheduled classes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                fontWeight = FontWeight.Medium,
                            )
                            val dateRange = if (holiday.startDateEpochDay == holiday.endDateEpochDay) {
                                AttendXFormatters.formatEpochDay(holiday.startDateEpochDay)
                            } else {
                                "${AttendXFormatters.formatEpochDay(holiday.startDateEpochDay)} – ${AttendXFormatters.formatEpochDay(holiday.endDateEpochDay)}"
                            }
                            Text(
                                text = dateRange,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { onDeleteHoliday(holiday.id) }) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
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

    val labelError = attempted && label.trim().isEmpty()
    val rangeError = endEpochDay < startEpochDay

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Holiday Range") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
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
            Button(
                onClick = {
                    attempted = true
                    if (label.trim().isNotEmpty() && !rangeError) {
                        onSave(label.trim(), startEpochDay, endEpochDay)
                    }
                },
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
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
