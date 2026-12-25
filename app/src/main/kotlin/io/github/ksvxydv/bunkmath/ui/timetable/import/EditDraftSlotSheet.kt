package io.github.ksvxydv.bunkmath.ui.timetable

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSlotDraft
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSubjectDraft
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import io.github.ksvxydv.bunkmath.ui.components.CosmicModalBottomSheet
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.obsidianGlass
import io.github.ksvxydv.bunkmath.ui.components.rememberCurrentDarkMix
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens

internal const val SLOT_EDITOR_ADD_KEY = "__add_draft_slot__"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditDraftSlotSheet(
    subjects: List<ImportedSubjectDraft>,
    initialSlot: ImportedSlotDraft?,
    defaultLabUnits: Int = 1,
    onDismiss: () -> Unit,
    onSave: (
        subjectId: String,
        dayOfWeek: Int,
        startTime: String,
        endTime: String,
        componentType: String,
        room: String,
        units: Int?,
    ) -> Unit,
) {
    val extColors = BunkMathThemeTokens.colors
    val darkMix = rememberCurrentDarkMix()
    val defaultSubjectId = remember(subjects, initialSlot) {
        initialSlot?.subjectDraftId?.takeIf { id -> subjects.any { it.draftId == id } }
            ?: subjects.firstOrNull { it.isIncluded }?.draftId
            ?: subjects.firstOrNull()?.draftId.orEmpty()
    }
    val initialStart = remember(initialSlot) {
        initialSlot?.let { TimetableImportViewModel.formatMinutesAscii(it.startTimeMinutes) } ?: "09:00"
    }
    val initialEnd = remember(initialSlot) {
        initialSlot?.let { TimetableImportViewModel.formatMinutesAscii(it.endTimeMinutes) } ?: "10:00"
    }
    val stateKey = initialSlot?.draftId ?: SLOT_EDITOR_ADD_KEY

    var selectedSubjectId by rememberSaveable(stateKey) { mutableStateOf(defaultSubjectId) }
    var subjectMenuExpanded by remember { mutableStateOf(false) }
    var selectedDayOfWeek by rememberSaveable(stateKey) { mutableIntStateOf(initialSlot?.dayOfWeek ?: 1) }
    var startTimeText by rememberSaveable(stateKey) { mutableStateOf(initialStart) }
    var endTimeText by rememberSaveable(stateKey) { mutableStateOf(initialEnd) }
    var selectedComponentName by rememberSaveable(stateKey) {
        mutableStateOf(
            when {
                initialSlot == null -> ComponentType.LECTURE.name
                else -> initialSlot.componentType?.name.orEmpty()
            },
        )
    }
    var selectedUnits by rememberSaveable(stateKey) {
        mutableIntStateOf(initialSlot?.units?.coerceIn(1, 3) ?: 1)
    }
    var hasExplicitUnitsChange by rememberSaveable(stateKey) {
        mutableStateOf(initialSlot?.hasExplicitUnitsOverride == true)
    }
    var roomText by rememberSaveable(stateKey) { mutableStateOf(initialSlot?.roomNumber.orEmpty()) }

    val selectedSubject = subjects.firstOrNull { it.draftId == selectedSubjectId }
        ?: subjects.firstOrNull()
    val selectedComponent = remember(selectedComponentName) {
        runCatching { ComponentType.valueOf(selectedComponentName) }.getOrNull()
    }

    val startMinutes = TimetableImportViewModel.parseStrict24hTimeToMinutes(startTimeText, allow2400 = false)
    val endMinutes = TimetableImportViewModel.parseStrict24hTimeToMinutes(endTimeText, allow2400 = true)
    val timeError = when {
        startMinutes == null -> "Use 24h HH:mm for start time (e.g., 09:00)."
        endMinutes == null -> "Use 24h HH:mm for end time (e.g., 10:00)."
        endMinutes <= startMinutes -> "End time must be after start time."
        else -> null
    }
    val isFormValid = selectedSubject != null &&
        selectedComponent != null &&
        selectedDayOfWeek in 1..7 &&
        timeError == null

    CosmicModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (initialSlot == null) "Add Class" else "Edit Class",
                style = MaterialTheme.typography.headlineMedium,
            )

            // Subject selector (compact monochrome dropdown)
            ExposedDropdownMenuBox(
                expanded = subjectMenuExpanded,
                onExpandedChange = { subjectMenuExpanded = it },
            ) {
                val subjectDisplay = selectedSubject?.let { subj ->
                    val resolvedName = subj.name.trim().ifEmpty { "Untitled Subject" }
                    val code = subj.code?.trim()?.takeIf { it.isNotEmpty() }
                    if (code != null) "$resolvedName ($code)" else resolvedName
                }.orEmpty()
                OutlinedTextField(
                    value = subjectDisplay,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    label = { Text("Subject") },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = subjectMenuExpanded)
                    },
                    modifier = Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth()
                        .testTag("slot_subject_dropdown"),
                )
                ExposedDropdownMenu(
                    expanded = subjectMenuExpanded,
                    onDismissRequest = { subjectMenuExpanded = false },
                ) {
                    subjects.forEach { subject ->
                        val resolvedName = subject.name.trim().ifEmpty { "Untitled Subject" }
                        val code = subject.code?.trim()?.takeIf { it.isNotEmpty() }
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
                                    Text(
                                        text = if (code != null) "$resolvedName ($code)" else resolvedName,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            },
                            onClick = {
                                selectedSubjectId = subject.draftId
                                subjectMenuExpanded = false
                            },
                        )
                    }
                }
            }

            // Day selector (Mon-Sun monochrome chips)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Day",
                    style = MaterialTheme.typography.labelMedium,
                    color = extColors.muted,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (1..7).forEach { day ->
                        val label = BunkMathFormatters.formatDayOfWeekShort(day)
                        val isSelected = selectedDayOfWeek == day
                        val chipShape = RoundedCornerShape(10.dp)
                        val chipModifier = Modifier
                            .heightIn(min = 48.dp)
                            .widthIn(min = 48.dp)
                            .clip(chipShape)
                            .then(
                                if (isSelected) {
                                    Modifier
                                } else {
                                    Modifier.obsidianGlass(
                                        shape = chipShape,
                                        level = ObsidianGlassLevel.Subtle,
                                        darkMix = darkMix,
                                    )
                                },
                            )
                            .clickable { selectedDayOfWeek = day }
                            .semantics {
                                contentDescription = if (isSelected) "$label, selected" else label
                            }
                        Surface(
                            modifier = chipModifier,
                            shape = chipShape,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                            contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // Start Time & End Time (24h HH:mm)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = startTimeText,
                        onValueChange = { startTimeText = it },
                        label = { Text("Start (HH:mm)") },
                        placeholder = { Text("09:00") },
                        singleLine = true,
                        isError = startMinutes == null || (endMinutes != null && endMinutes <= startMinutes),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("slot_start_time_field"),
                    )
                    OutlinedTextField(
                        value = endTimeText,
                        onValueChange = { endTimeText = it },
                        label = { Text("End (HH:mm)") },
                        placeholder = { Text("10:00") },
                        singleLine = true,
                        isError = endMinutes == null || (startMinutes != null && endMinutes <= startMinutes),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("slot_end_time_field"),
                    )
                }
                if (timeError != null) {
                    Text(
                        text = timeError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("slot_time_error"),
                    )
                }
            }

            // Component Type (L / T / P monochrome segmented chips)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Type",
                    style = MaterialTheme.typography.labelMedium,
                    color = extColors.muted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val types = listOf(
                        ComponentType.LECTURE to "L",
                        ComponentType.TUTORIAL to "T",
                        ComponentType.LAB to "P",
                    )
                    types.forEach { (type, shortCode) ->
                        val isSelected = selectedComponent == type
                        val fullLabel = BunkMathFormatters.componentLabel(type)
                        val typeShape = RoundedCornerShape(10.dp)
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(typeShape)
                                .then(
                                    if (isSelected) {
                                        Modifier
                                    } else {
                                        Modifier.obsidianGlass(
                                            shape = typeShape,
                                            level = ObsidianGlassLevel.Subtle,
                                            darkMix = darkMix,
                                        )
                                    },
                                )
                                .clickable {
                                    if (selectedComponentName != type.name) {
                                        selectedComponentName = type.name
                                        if (!hasExplicitUnitsChange) {
                                            selectedUnits = if (type == ComponentType.LAB) {
                                                defaultLabUnits.coerceIn(1, 3)
                                            } else {
                                                1
                                            }
                                        }
                                    }
                                }
                                .semantics {
                                    contentDescription = if (isSelected) "$fullLabel, selected" else fullLabel
                                },
                            shape = typeShape,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                            contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    text = shortCode,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                                Text(
                                    text = fullLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                                    } else {
                                        extColors.muted
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Per-slot Weightage override (1 | 2 | 3) — rotation-safe monochrome chips
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Weightage",
                    style = MaterialTheme.typography.labelMedium,
                    color = extColors.muted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(1, 2, 3).forEach { weight ->
                        val isSelected = selectedUnits == weight
                        val weightShape = RoundedCornerShape(10.dp)
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(weightShape)
                                .then(
                                    if (isSelected) {
                                        Modifier
                                    } else {
                                        Modifier.obsidianGlass(
                                            shape = weightShape,
                                            level = ObsidianGlassLevel.Subtle,
                                            darkMix = darkMix,
                                        )
                                    },
                                )
                                .clickable {
                                    selectedUnits = weight
                                    hasExplicitUnitsChange = true
                                }
                                .testTag("draft_slot_weightage_$weight")
                                .semantics {
                                    contentDescription = if (isSelected) {
                                        "Weightage $weight, selected"
                                    } else {
                                        "Weightage $weight"
                                    }
                                },
                            shape = weightShape,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                            contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "$weight",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // Room (optional)
            OutlinedTextField(
                value = roomText,
                onValueChange = { roomText = it },
                label = { Text("Room (optional)") },
                placeholder = { Text("e.g., LHC1, CCSF Lab") },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("slot_room_field"),
            )

            // Primary Save + Cancel actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                        .heightIn(min = 48.dp),
                ) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge)
                }
                Button(
                    onClick = {
                        val subject = selectedSubject ?: return@Button
                        val component = selectedComponent ?: return@Button
                        val typeCode = BunkMathFormatters.componentShortLabel(component)
                        onSave(
                            subject.draftId,
                            selectedDayOfWeek,
                            startTimeText.trim(),
                            endTimeText.trim(),
                            typeCode,
                            roomText.trim(),
                            if (hasExplicitUnitsChange) selectedUnits else null,
                        )
                    },
                    enabled = isFormValid,
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        disabledContentColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f),
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("save_class_button"),
                ) {
                    Text("Save Class", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
