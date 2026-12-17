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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import io.github.ksvxydv.attendx.ui.components.AttendXAlertDialog
import io.github.ksvxydv.attendx.ui.components.AttendXFloatingActionButton
import io.github.ksvxydv.attendx.ui.components.AttendXFormatters
import io.github.ksvxydv.attendx.ui.components.AttendXIcons
import io.github.ksvxydv.attendx.ui.components.AttendXModalBottomSheet
import io.github.ksvxydv.attendx.ui.components.AttendXTimePickerDialog
import io.github.ksvxydv.attendx.ui.components.ComponentShortBadge
import io.github.ksvxydv.attendx.ui.components.StripeCard
import io.github.ksvxydv.attendx.ui.components.motion.GlidingSegmentedControl
import io.github.ksvxydv.attendx.ui.components.motion.HoldToConfirmButton
import io.github.ksvxydv.attendx.ui.components.motion.MagneticContainer
import io.github.ksvxydv.attendx.ui.components.motion.OriginAwareMenuAnchor
import io.github.ksvxydv.attendx.ui.components.motion.OriginMenuAction
import io.github.ksvxydv.attendx.ui.components.motion.PulseConfirmButton
import io.github.ksvxydv.attendx.ui.components.motion.PulseConfirmState
import io.github.ksvxydv.attendx.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.attendx.ui.components.motion.rubberBandOverscroll
import io.github.ksvxydv.attendx.ui.theme.AttendXMetricText
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
import kotlinx.coroutines.delay

/** Weekly Timetable editor tab supporting Lectures, Tutorials, Practicals, and history-safe edits. */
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
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        floatingActionButton = {
            if (uiState.activeSemester != null && uiState.subjects.isNotEmpty()) {
                MagneticContainer { innerModifier ->
                    AttendXFloatingActionButton(onClick = { showAddSheet = true }) {
                        Icon(
                            imageVector = AttendXIcons.Plus,
                            contentDescription = "Add Timetable Slot",
                            modifier = innerModifier,
                        )
                    }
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
                modifier = Modifier.padding(vertical = 12.dp),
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
                        subtitle = "Tap + to schedule a Lecture, Tutorial, or Practical on this day.",
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .rubberBandOverscroll(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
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
                },
            )
        }

        deletingSlotItem?.let { item ->
            AttendXAlertDialog(
                onDismissRequest = { deletingSlotItem = null },
                title = { Text("Remove Scheduled Slot?") },
                text = {
                    Text(
                        "This closes ${item.subject.name} (${AttendXFormatters.componentLabel(item.slot.componentType)}) from future schedules while preserving all past attendance records.",
                    )
                },
                confirmButton = {
                    HoldToConfirmButton(
                        text = "Hold to Remove",
                        icon = AttendXIcons.Delete,
                        onConfirm = {
                            viewModel.deleteSlot(item.slot)
                            deletingSlotItem = null
                        },
                        shape = RoundedCornerShape(8.dp),
                    )
                },
                dismissButton = {
                    TextButton(
                        onClick = { deletingSlotItem = null },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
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
    val extColors = AttendXThemeTokens.colors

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
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onSelectDay(day) },
                shape = RoundedCornerShape(8.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    extColors.cardBackground
                },
                contentColor = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (selected) {
                        if (extColors.isDark) extColors.cyanHighlight else MaterialTheme.colorScheme.primary
                    } else {
                        extColors.border
                    },
                ),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = AttendXFormatters.formatDayOfWeekShort(day),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    )
                    Text(
                        text = if (count > 0) "$count" else "–",
                        style = AttendXMetricText.Code,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                        } else {
                            extColors.muted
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
    val extColors = AttendXThemeTokens.colors

    StripeCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(52.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(subject.colorArgb)),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = subject.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ComponentShortBadge(
                        componentType = slot.componentType,
                        count = slot.units,
                    )
                    Text(
                        text = AttendXFormatters.formatTimeRange(
                            slot.startTimeMinutes,
                            slot.endTimeMinutes,
                        ),
                        style = AttendXMetricText.Body,
                        color = extColors.muted,
                    )
                }
                if (!slot.roomNumber.isNullOrBlank()) {
                    Text(
                        text = "Room ${slot.roomNumber}",
                        style = MaterialTheme.typography.bodySmall,
                        color = extColors.muted,
                    )
                }
            }

            var menuExpanded by remember { mutableStateOf(false) }
            val menuActions = remember(item.slot.id) {
                listOf(
                    OriginMenuAction(
                        label = "Edit Slot",
                        icon = AttendXIcons.Edit,
                        onClick = onEdit,
                    ),
                    OriginMenuAction(
                        label = "Remove Slot",
                        icon = AttendXIcons.Delete,
                        isDestructive = true,
                        onClick = onDelete,
                    ),
                )
            }

            OriginAwareMenuAnchor(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                actions = menuActions,
            ) {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        imageVector = AttendXIcons.MoreHoriz,
                        contentDescription = "Slot options",
                        tint = extColors.muted,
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
    val extColors = AttendXThemeTokens.colors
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
    var saveState by remember { mutableStateOf(PulseConfirmState.IDLE) }
    val reducedMotion = rememberReducedMotion()

    LaunchedEffect(saveState) {
        if (saveState == PulseConfirmState.CONFIRMED) {
            delay(if (reducedMotion) 140L else 420L)
            onDismiss()
        }
    }

    val timeOrderInvalid = endTimeMinutes <= startTimeMinutes

    AttendXModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (existingSlot == null) "Add Timetable Slot" else "Edit Timetable Slot",
                style = MaterialTheme.typography.headlineMedium,
            )

            if (existingSlot != null) {
                Text(
                    text = "Saving creates a new slot version from today and closes the previous one so past records stay intact.",
                    style = MaterialTheme.typography.bodySmall,
                    color = extColors.muted,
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
                    shape = RoundedCornerShape(8.dp),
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
                text = "Component & Count",
                style = MaterialTheme.typography.labelMedium,
            )
            GlidingSegmentedControl(
                options = ComponentType.entries,
                selectedIndex = ComponentType.entries.indexOf(componentType),
                onSelect = { _, type ->
                    componentType = type
                    if (existingSlot == null) {
                        units = type.defaultUnits
                    }
                },
                labelProvider = { AttendXFormatters.componentLabel(it) },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Classes per slot",
                    style = MaterialTheme.typography.titleMedium,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { if (units > 1) units-- },
                        enabled = units > 1,
                    ) {
                        Icon(AttendXIcons.Minus, contentDescription = "Decrease classes")
                    }
                    Text(
                        text = "$units",
                        style = AttendXMetricText.Title,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    IconButton(onClick = { if (units < 10) units++ }) {
                        Icon(AttendXIcons.Plus, contentDescription = "Increase classes")
                    }
                }
            }

            Text(
                text = "Day of Week",
                style = MaterialTheme.typography.labelMedium,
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
                        shape = CircleShape,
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
                shape = RoundedCornerShape(8.dp),
                label = { Text("Room (optional)") },
                placeholder = { Text("e.g., LH-204") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (existingSlot == null && todayEpochDay > semester.startDateEpochDay) {
                val effectiveOptions = listOf(false, true)
                GlidingSegmentedControl(
                    options = effectiveOptions,
                    selectedIndex = if (effectiveFromStart) 1 else 0,
                    onSelect = { _, fromStart -> effectiveFromStart = fromStart },
                    labelProvider = { fromStart ->
                        if (fromStart) "From Semester Start" else "Active from Today"
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, extColors.border),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp),
                ) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge)
                }
                PulseConfirmButton(
                    text = if (existingSlot == null) "Add Slot" else "Save Slot",
                    confirmedText = "Saved",
                    state = saveState,
                    enabled = selectedSubject != null && !timeOrderInvalid,
                    onClick = {
                        val subject = selectedSubject ?: return@PulseConfirmButton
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
                        saveState = PulseConfirmState.CONFIRMED
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp),
                )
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
    val extColors = AttendXThemeTokens.colors
    Surface(
        modifier = modifier
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, extColors.border),
        color = extColors.subtleSurface,
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = extColors.muted,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = AttendXFormatters.formatTimeMinutes(minutes),
                style = AttendXMetricText.Body,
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
            color = AttendXThemeTokens.colors.subtleSurface,
            contentColor = MaterialTheme.colorScheme.primary,
            border = BorderStroke(1.dp, AttendXThemeTokens.colors.border),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = AttendXIcons.TimetableOutlined,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = AttendXThemeTokens.colors.muted,
        )
    }
}
