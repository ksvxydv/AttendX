package io.github.ksvxydv.bunkmath.ui.timetable

import android.net.Uri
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.ui.components.BunkMathAlertDialog
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFloatingActionButton
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.BunkMathModalBottomSheet
import io.github.ksvxydv.bunkmath.ui.components.BunkMathTimePickerDialog
import io.github.ksvxydv.bunkmath.ui.components.ComponentShortBadge
import io.github.ksvxydv.bunkmath.ui.components.StripeCard
import io.github.ksvxydv.bunkmath.ui.components.motion.GlidingSegmentedControl
import io.github.ksvxydv.bunkmath.ui.components.motion.HoldToConfirmButton
import io.github.ksvxydv.bunkmath.ui.components.motion.MagneticContainer
import io.github.ksvxydv.bunkmath.ui.components.motion.OriginAwareMenuAnchor
import io.github.ksvxydv.bunkmath.ui.components.motion.OriginMenuAction
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmButton
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmState
import io.github.ksvxydv.bunkmath.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.bunkmath.ui.components.motion.rubberBandOverscroll
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import kotlinx.coroutines.delay

/** Weekly Timetable editor tab supporting Lectures, Tutorials, Practicals, and history-safe edits. */
@Composable
fun TimetableScreen(
    modifier: Modifier = Modifier,
    defaultLabUnits: Int = 1,
    viewModel: TimetableViewModel = hiltViewModel(),
    externalScanTrigger: Int = 0,
    onScanSessionCreated: (sessionId: String) -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showAddSheet by rememberSaveable { mutableStateOf(false) }
    var showScanSourceSheet by rememberSaveable { mutableStateOf(false) }
    var lastHandledScanTrigger by rememberSaveable { mutableIntStateOf(externalScanTrigger) }
    var editingSlotId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingSlotId by rememberSaveable { mutableStateOf<String?>(null) }
    val allSlotItems = remember(uiState.slotsByDay) {
        uiState.slotsByDay.values.flatten()
    }
    val editingSlotItem = editingSlotId?.let { id -> allSlotItems.firstOrNull { it.slot.id == id } }
    val deletingSlotItem = deletingSlotId?.let { id -> allSlotItems.firstOrNull { it.slot.id == id } }

    LaunchedEffect(externalScanTrigger) {
        if (externalScanTrigger > lastHandledScanTrigger) {
            lastHandledScanTrigger = externalScanTrigger
            showScanSourceSheet = true
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        floatingActionButton = {
            if (uiState.activeSemester != null && uiState.subjects.isNotEmpty()) {
                MagneticContainer { innerModifier ->
                    BunkMathFloatingActionButton(onClick = { showAddSheet = true }) {
                        Icon(
                            imageVector = BunkMathIcons.Plus,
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
                        subtitle = "Create subjects in the Subjects tab, or scan your university timetable chart to import everything at once.",
                        onScanTimetable = { showScanSourceSheet = true },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                    )
                }

                uiState.selectedDaySlots.isEmpty() -> {
                    EmptyTimetableState(
                        title = "No classes on ${BunkMathFormatters.formatDayOfWeekFull(uiState.selectedDayOfWeek)}",
                        subtitle = "Tap + to schedule a Lecture, Tutorial, or Practical on this day, or scan a timetable chart.",
                        onScanTimetable = if (uiState.slotsByDay.isEmpty()) {
                            { showScanSourceSheet = true }
                        } else {
                            null
                        },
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
                                onEdit = { editingSlotId = item.slot.id },
                                onDelete = { deletingSlotId = item.slot.id },
                            )
                        }
                        item(key = "fab_spacer") {
                            Spacer(modifier = Modifier.height(72.dp))
                        }
                    }
                }
            }
        }

        if (showScanSourceSheet) {
            TimetableSourcePickerSheet(
                onDismiss = { showScanSourceSheet = false },
                onSourcesSelected = { uris, mimeTypes ->
                    val sessionId = viewModel.createScanSession(uris, mimeTypes)
                    onScanSessionCreated(sessionId)
                },
            )
        }

        if (showAddSheet) {
            SlotEditorBottomSheet(
                subjects = uiState.subjects,
                semester = semester,
                todayEpochDay = uiState.todayEpochDay,
                initialDayOfWeek = uiState.selectedDayOfWeek,
                defaultLabUnits = defaultLabUnits,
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
                defaultLabUnits = defaultLabUnits,
                existingSlot = item.slot,
                onDismiss = { editingSlotId = null },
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
            BunkMathAlertDialog(
                onDismissRequest = { deletingSlotId = null },
                title = { Text("Remove Scheduled Slot?") },
                text = {
                    Text(
                        "This closes ${item.subject.name} (${BunkMathFormatters.componentLabel(item.slot.componentType)}) from future schedules while preserving all past attendance records.",
                    )
                },
                confirmButton = {
                    HoldToConfirmButton(
                        text = "Hold to Remove",
                        icon = BunkMathIcons.Delete,
                        onConfirm = {
                            viewModel.deleteSlot(item.slot)
                            deletingSlotId = null
                        },
                        shape = RoundedCornerShape(8.dp),
                    )
                },
                dismissButton = {
                    TextButton(
                        onClick = { deletingSlotId = null },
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
internal fun DayOfWeekStrip(
    selectedDayOfWeek: Int,
    slotCounts: Map<Int, Int>,
    onSelectDay: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = BunkMathThemeTokens.colors

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        (1..7).forEach { day ->
            val selectedDay = day == selectedDayOfWeek
            val count = slotCounts[day] ?: 0
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .semantics {
                        selected = selectedDay
                        contentDescription = "${BunkMathFormatters.formatDayOfWeekFull(day)}, $count ${if (count == 1) "class" else "classes"}"
                    }
                    .clickable { onSelectDay(day) },
                shape = RoundedCornerShape(8.dp),
                color = if (selectedDay) {
                    MaterialTheme.colorScheme.primary
                } else {
                    extColors.cardBackground
                },
                contentColor = if (selectedDay) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (selectedDay) {
                        if (extColors.isDark) extColors.cyanHighlight else MaterialTheme.colorScheme.primary
                    } else {
                        extColors.border
                    },
                ),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = BunkMathFormatters.formatDayOfWeekShort(day),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selectedDay) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = if (count > 0) "$count" else "–",
                        style = BunkMathMetricText.Code,
                        color = if (selectedDay) {
                            MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                        } else {
                            extColors.muted
                        },
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
internal fun DayOfWeekChipRow(
    selectedDayOfWeek: Int,
    onSelectDay: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = BunkMathThemeTokens.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        (1..7).forEach { day ->
            val isSelected = selectedDayOfWeek == day
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .semantics {
                        selected = isSelected
                        contentDescription = BunkMathFormatters.formatDayOfWeekFull(day)
                    }
                    .clickable { onSelectDay(day) },
                shape = RoundedCornerShape(8.dp),
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    extColors.subtleSurface
                },
                contentColor = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        extColors.border
                    },
                ),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = BunkMathFormatters.formatDayOfWeekShort(day),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
internal fun TimetableSlotCard(
    item: TimetableSlotItem,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val slot = item.slot
    val subject = item.subject
    val extColors = BunkMathThemeTokens.colors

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
                        text = BunkMathFormatters.formatTimeRange(
                            slot.startTimeMinutes,
                            slot.endTimeMinutes,
                        ),
                        style = BunkMathMetricText.Body,
                        color = extColors.muted,
                    )
                }
                val trimmedRoom = slot.roomNumber?.trim()?.takeIf { it.isNotEmpty() }
                if (trimmedRoom != null) {
                    Text(
                        text = trimmedRoom,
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
                        icon = BunkMathIcons.Edit,
                        onClick = onEdit,
                    ),
                    OriginMenuAction(
                        label = "Remove Slot",
                        icon = BunkMathIcons.Delete,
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
                        imageVector = BunkMathIcons.MoreHoriz,
                        contentDescription = "Slot options",
                        tint = extColors.muted,
                    )
                }
            }
        }
    }
}

internal fun defaultUnitsForComponent(
    componentType: ComponentType,
    defaultLabUnits: Int,
): Int = when (componentType) {
    ComponentType.LAB -> if (defaultLabUnits == 2) 2 else 1
    ComponentType.LECTURE, ComponentType.TUTORIAL -> 1
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SlotEditorBottomSheet(
    subjects: List<Subject>,
    semester: Semester,
    todayEpochDay: Long,
    initialDayOfWeek: Int,
    defaultLabUnits: Int = 1,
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
    val extColors = BunkMathThemeTokens.colors
    val slotKey = existingSlot?.id ?: "new_slot"
    var selectedSubjectId by rememberSaveable(slotKey) {
        mutableStateOf(existingSlot?.subjectId ?: subjects.firstOrNull()?.id)
    }
    val selectedSubject = subjects.firstOrNull { it.id == selectedSubjectId } ?: subjects.firstOrNull()
    var subjectMenuExpanded by remember { mutableStateOf(false) }
    var componentType by rememberSaveable(slotKey) {
        mutableStateOf(existingSlot?.componentType ?: ComponentType.LECTURE)
    }
    var units by rememberSaveable(slotKey) {
        mutableIntStateOf(
            existingSlot?.units ?: defaultUnitsForComponent(ComponentType.LECTURE, defaultLabUnits),
        )
    }
    var dayOfWeek by rememberSaveable(slotKey) {
        mutableIntStateOf(existingSlot?.dayOfWeek ?: initialDayOfWeek)
    }
    var startTimeMinutes by rememberSaveable(slotKey) {
        mutableIntStateOf(existingSlot?.startTimeMinutes ?: 540)
    }
    var endTimeMinutes by rememberSaveable(slotKey) {
        mutableIntStateOf(existingSlot?.endTimeMinutes ?: 600)
    }
    var roomNumber by rememberSaveable(slotKey) {
        mutableStateOf(existingSlot?.roomNumber ?: "")
    }
    var effectiveFromStart by rememberSaveable(slotKey) {
        mutableStateOf(false)
    }

    var pickingStartTime by rememberSaveable(slotKey) { mutableStateOf(false) }
    var pickingEndTime by rememberSaveable(slotKey) { mutableStateOf(false) }
    var saveState by remember { mutableStateOf(PulseConfirmState.IDLE) }
    val reducedMotion = rememberReducedMotion()

    LaunchedEffect(saveState) {
        if (saveState == PulseConfirmState.CONFIRMED) {
            delay(if (reducedMotion) 140L else 420L)
            onDismiss()
        }
    }

    val timeOrderInvalid = endTimeMinutes <= startTimeMinutes

    BunkMathModalBottomSheet(onDismissRequest = onDismiss) {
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
                                selectedSubjectId = subject.id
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
                        units = defaultUnitsForComponent(type, defaultLabUnits)
                    }
                },
                labelProvider = { BunkMathFormatters.componentLabel(it) },
            )

            val weightageOptions = remember(existingSlot?.units) {
                val base = listOf(1, 2, 3)
                val existingUnits = existingSlot?.units
                if (existingUnits != null && existingUnits !in base) {
                    (base + existingUnits).sorted()
                } else {
                    base
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Weightage",
                    style = MaterialTheme.typography.labelMedium,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    weightageOptions.forEach { weight ->
                        val selected = units == weight
                        val chipBg = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            extColors.subtleSurface
                        }
                        val chipFg = if (selected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                        val chipBorder = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            extColors.border
                        }
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { units = weight }
                                .testTag("slot_weightage_$weight"),
                            shape = RoundedCornerShape(8.dp),
                            color = chipBg,
                            contentColor = chipFg,
                            border = BorderStroke(1.dp, chipBorder),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (weight == 1) "1 class" else "$weight classes",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }

            Text(
                text = "Day of Week",
                style = MaterialTheme.typography.labelMedium,
            )
            DayOfWeekChipRow(
                selectedDayOfWeek = dayOfWeek,
                onSelectDay = { dayOfWeek = it },
            )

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
        BunkMathTimePickerDialog(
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
        BunkMathTimePickerDialog(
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
    val extColors = BunkMathThemeTokens.colors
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
                text = BunkMathFormatters.formatTimeMinutes(minutes),
                style = BunkMathMetricText.Body,
            )
        }
    }
}

@Composable
private fun EmptyTimetableState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onScanTimetable: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            modifier = Modifier.size(72.dp),
            shape = CircleShape,
            color = BunkMathThemeTokens.colors.subtleSurface,
            contentColor = MaterialTheme.colorScheme.primary,
            border = BorderStroke(1.dp, BunkMathThemeTokens.colors.border),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = BunkMathIcons.TimetableOutlined,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = BunkMathThemeTokens.colors.muted,
            textAlign = TextAlign.Center,
        )
        if (onScanTimetable != null) {
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onScanTimetable,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(
                    imageVector = BunkMathIcons.ScanTimetable,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Scan Timetable Chart",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}
