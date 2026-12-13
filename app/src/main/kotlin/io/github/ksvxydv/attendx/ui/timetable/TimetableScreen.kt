package io.github.ksvxydv.attendx.ui.timetable

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ksvxydv.attendx.domain.model.ComponentType
import io.github.ksvxydv.attendx.domain.model.Semester
import io.github.ksvxydv.attendx.domain.model.Subject
import io.github.ksvxydv.attendx.domain.model.TimetableSlot
import io.github.ksvxydv.attendx.ui.components.AttendXFormatters
import io.github.ksvxydv.attendx.ui.components.AttendXTimePickerDialog

/** Weekly Timetable editor tab supporting Lectures, Tutorials, Labs, and history-safe edits. */
@Composable
fun TimetableScreen(
    modifier: Modifier = Modifier,
    viewModel: TimetableViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showAddSheet by remember { mutableStateOf(false) }
    var editingSlotItem by remember { mutableStateOf<TimetableSlotItem?>(null) }
    var deletingSlotItem by remember { mutableStateOf<TimetableSlotItem?>(null) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        floatingActionButton = {
            if (uiState.activeSemester != null && uiState.subjects.isNotEmpty()) {
                FloatingActionButton(onClick = { showAddSheet = true }) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = "Add Timetable Slot",
                    )
                }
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

        val semester = uiState.activeSemester ?: return@Scaffold

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            DayOfWeekStrip(
                selectedDayOfWeek = uiState.selectedDayOfWeek,
                slotCounts = (1..7).associateWith { day -> uiState.slotsByDay[day]?.size ?: 0 },
                onSelectDay = viewModel::selectDayOfWeek,
                modifier = Modifier.padding(vertical = 10.dp),
            )

            when {
                uiState.subjects.isEmpty() -> {
                    EmptyTimetableState(
                        title = "Add subjects first",
                        subtitle = "Create at least one active subject in the Subjects tab before building your weekly timetable.",
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                    )
                }

                uiState.selectedDaySlots.isEmpty() -> {
                    EmptyTimetableState(
                        title = "No classes on ${AttendXFormatters.formatDayOfWeekFull(uiState.selectedDayOfWeek)}",
                        subtitle = "Tap + to schedule a Lecture, Tutorial, or Lab on this day.",
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(
                            items = uiState.selectedDaySlots,
                            key = { it.slot.id },
                        ) { item ->
                            TimetableSlotCard(
                                item = item,
                                onEdit = { editingSlotItem = item },
                                onDelete = { deletingSlotItem = item },
                            )
                        }
                        item(key = "fab_spacer") {
                            Spacer(modifier = Modifier.height(72.dp))
                        }
                    }
                }
            }
        }

        if (showAddSheet) {
            SlotEditorBottomSheet(
                subjects = uiState.subjects,
                semester = semester,
                todayEpochDay = uiState.todayEpochDay,
                initialDayOfWeek = uiState.selectedDayOfWeek,
                existingSlot = null,
                onDismiss = { showAddSheet = false },
                onSave = { subjectId, componentType, units, dayOfWeek, startMins, endMins, room, effectiveFrom ->
                    viewModel.addSlot(
                        subjectId = subjectId,
                        componentType = componentType,
                        units = units,
                        dayOfWeek = dayOfWeek,
                        startTimeMinutes = startMins,
                        endTimeMinutes = endMins,
                        roomNumber = room,
                        effectiveFromEpochDay = effectiveFrom,
                    )
                    showAddSheet = false
                },
            )
        }

        editingSlotItem?.let { item ->
            SlotEditorBottomSheet(
                subjects = uiState.subjects,
                semester = semester,
                todayEpochDay = uiState.todayEpochDay,
                initialDayOfWeek = item.slot.dayOfWeek,
                existingSlot = item.slot,
                onDismiss = { editingSlotItem = null },
                onSave = { subjectId, componentType, units, dayOfWeek, startMins, endMins, room, _ ->
                    viewModel.editSlot(
                        oldSlot = item.slot,
                        subjectId = subjectId,
                        componentType = componentType,
                        units = units,
                        dayOfWeek = dayOfWeek,
                        startTimeMinutes = startMins,
                        endTimeMinutes = endMins,
                        roomNumber = room,
                    )
                    editingSlotItem = null
                },
            )
        }

        deletingSlotItem?.let { item ->
            AlertDialog(
                onDismissRequest = { deletingSlotItem = null },
                title = { Text("Remove Scheduled Slot?") },
                text = {
                    Text(
                        "This closes ${item.subject.name} (${AttendXFormatters.componentLabel(item.slot.componentType)}) from future schedules while preserving all past attendance records.",
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.deleteSlot(item.slot)
                            deletingSlotItem = null
                        },
                    ) {
                        Text("Remove")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { deletingSlotItem = null }) {
                        Text("Cancel")
                    }
                },
            )
        }
    }
}

@Composable
private fun DayOfWeekStrip(
    selectedDayOfWeek: Int,
    slotCounts: Map<Int, Int>,
    onSelectDay: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        (1..7).forEach { day ->
            val selected = day == selectedDayOfWeek
            val count = slotCounts[day] ?: 0
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSelectDay(day) },
                shape = RoundedCornerShape(14.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                contentColor = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                border = if (!selected && count > 0) {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                } else {
                    null
                },
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = AttendXFormatters.formatDayOfWeekShort(day),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    )
                    Text(
                        text = if (count > 0) "$count" else "–",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TimetableSlotCard(
    item: TimetableSlotItem,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val slot = item.slot
    val subject = item.subject

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(52.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(subject.colorArgb)),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = subject.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Text(
                            text = "${AttendXFormatters.componentLabel(slot.componentType)} · ${slot.units}u",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = AttendXFormatters.formatTimeRange(
                            slot.startTimeMinutes,
                            slot.endTimeMinutes,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!slot.roomNumber.isNullOrBlank()) {
                    Text(
                        text = "Room ${slot.roomNumber}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row {
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = "Edit slot",
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Remove slot",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlotEditorBottomSheet(
    subjects: List<Subject>,
    semester: Semester,
    todayEpochDay: Long,
    initialDayOfWeek: Int,
    existingSlot: TimetableSlot?,
    onDismiss: () -> Unit,
    onSave: (
        subjectId: String,
        componentType: ComponentType,
        units: Int,
        dayOfWeek: Int,
        startTimeMinutes: Int,
        endTimeMinutes: Int,
        roomNumber: String?,
        effectiveFromEpochDay: Long,
    ) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedSubject by remember(existingSlot, subjects) {
        mutableStateOf(
            existingSlot?.let { slot -> subjects.firstOrNull { it.id == slot.subjectId } }
                ?: subjects.firstOrNull(),
        )
    }
    var subjectMenuExpanded by remember { mutableStateOf(false) }
    var componentType by remember(existingSlot) {
        mutableStateOf(existingSlot?.componentType ?: ComponentType.LECTURE)
    }
    var units by remember(existingSlot) {
        mutableIntStateOf(existingSlot?.units ?: ComponentType.LECTURE.defaultUnits)
    }
    var dayOfWeek by remember(existingSlot, initialDayOfWeek) {
        mutableIntStateOf(existingSlot?.dayOfWeek ?: initialDayOfWeek)
    }
    var startTimeMinutes by remember(existingSlot) {
        mutableIntStateOf(existingSlot?.startTimeMinutes ?: 540)
    }
    var endTimeMinutes by remember(existingSlot) {
        mutableIntStateOf(existingSlot?.endTimeMinutes ?: 600)
    }
    var roomNumber by remember(existingSlot) {
        mutableStateOf(existingSlot?.roomNumber ?: "")
    }
    var effectiveFromStart by remember(existingSlot) {
        mutableStateOf(false)
    }

    var pickingStartTime by remember { mutableStateOf(false) }
    var pickingEndTime by remember { mutableStateOf(false) }

    val timeOrderInvalid = endTimeMinutes <= startTimeMinutes

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (existingSlot == null) "Add Timetable Slot" else "Edit Timetable Slot",
                style = MaterialTheme.typography.titleLarge,
            )

            if (existingSlot != null) {
                Text(
                    text = "Saving creates a new slot version from today and closes the previous one so past records stay intact.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ExposedDropdownMenuBox(
                expanded = subjectMenuExpanded,
                onExpandedChange = { subjectMenuExpanded = it },
            ) {
                OutlinedTextField(
                    value = selectedSubject?.name.orEmpty(),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Subject") },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = subjectMenuExpanded)
                    },
                    modifier = Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                )
                ExposedDropdownMenu(
                    expanded = subjectMenuExpanded,
                    onDismissRequest = { subjectMenuExpanded = false },
                ) {
                    subjects.forEach { subject ->
                        DropdownMenuItem(
                            text = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(Color(subject.colorArgb)),
                                    )
                                    Text(subject.name)
                                }
                            },
                            onClick = {
                                selectedSubject = subject
                                subjectMenuExpanded = false
                            },
                        )
                    }
                }
            }

            Text(
                text = "Component & Weight",
                style = MaterialTheme.typography.labelLarge,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ComponentType.entries.forEach { type ->
                    FilterChip(
                        selected = componentType == type,
                        onClick = {
                            componentType = type
                            if (existingSlot == null) {
                                units = type.defaultUnits
                            }
                        },
                        label = { Text(AttendXFormatters.componentLabel(type)) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Attendance Units",
                    style = MaterialTheme.typography.titleMedium,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { if (units > 1) units-- },
                        enabled = units > 1,
                    ) {
                        Icon(Icons.Outlined.Remove, contentDescription = "Decrease units")
                    }
                    Text(
                        text = "$units",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    IconButton(onClick = { if (units < 10) units++ }) {
                        Icon(Icons.Outlined.Add, contentDescription = "Increase units")
                    }
                }
            }

            Text(
                text = "Day of Week",
                style = MaterialTheme.typography.labelLarge,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                (1..7).forEach { day ->
                    FilterChip(
                        selected = dayOfWeek == day,
                        onClick = { dayOfWeek = day },
                        label = { Text(AttendXFormatters.formatDayOfWeekShort(day)) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TimeFieldCard(
                    label = "Start",
                    minutes = startTimeMinutes,
                    onClick = { pickingStartTime = true },
                    modifier = Modifier.weight(1f),
                )
                TimeFieldCard(
                    label = "End",
                    minutes = endTimeMinutes,
                    onClick = { pickingEndTime = true },
                    modifier = Modifier.weight(1f),
                )
            }

            if (timeOrderInvalid) {
                Text(
                    text = "End time must be after start time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            OutlinedTextField(
                value = roomNumber,
                onValueChange = { roomNumber = it },
                label = { Text("Room (optional)") },
                placeholder = { Text("e.g., LH-204") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (existingSlot == null && todayEpochDay > semester.startDateEpochDay) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !effectiveFromStart,
                        onClick = { effectiveFromStart = false },
                        label = { Text("Active from Today") },
                    )
                    FilterChip(
                        selected = effectiveFromStart,
                        onClick = { effectiveFromStart = true },
                        label = { Text("From Semester Start") },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        val subject = selectedSubject ?: return@Button
                        val effectiveFrom = if (effectiveFromStart) {
                            semester.startDateEpochDay
                        } else {
                            maxOf(todayEpochDay, semester.startDateEpochDay)
                        }
                        onSave(
                            subject.id,
                            componentType,
                            units,
                            dayOfWeek,
                            startTimeMinutes,
                            endTimeMinutes,
                            roomNumber.trim().ifEmpty { null },
                            effectiveFrom,
                        )
                    },
                    enabled = selectedSubject != null && !timeOrderInvalid,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (existingSlot == null) "Add Slot" else "Save Slot")
                }
            }
        }
    }

    if (pickingStartTime) {
        AttendXTimePickerDialog(
            title = "Start Time",
            initialMinutes = startTimeMinutes,
            onDismiss = { pickingStartTime = false },
            onTimeSelected = { picked ->
                startTimeMinutes = picked
                if (endTimeMinutes <= picked) {
                    endTimeMinutes = (picked + 60).coerceAtMost(1440)
                }
                pickingStartTime = false
            },
        )
    }

    if (pickingEndTime) {
        AttendXTimePickerDialog(
            title = "End Time",
            initialMinutes = endTimeMinutes.coerceAtMost(1439),
            onDismiss = { pickingEndTime = false },
            onTimeSelected = { picked ->
                endTimeMinutes = picked
                pickingEndTime = false
            },
        )
    }
}

@Composable
private fun TimeFieldCard(
    label: String,
    minutes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = AttendXFormatters.formatTimeMinutes(minutes),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun EmptyTimetableState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            modifier = Modifier.size(72.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = null,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
