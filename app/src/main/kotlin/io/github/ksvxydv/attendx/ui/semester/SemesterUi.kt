package io.github.ksvxydv.attendx.ui.semester

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.attendx.domain.model.ExcusedPolicy
import io.github.ksvxydv.attendx.domain.model.Semester
import io.github.ksvxydv.attendx.ui.components.AttendXDatePickerDialog
import io.github.ksvxydv.attendx.ui.components.AttendXFormatters
import io.github.ksvxydv.attendx.ui.components.AttendXIcons
import io.github.ksvxydv.attendx.ui.components.CosmicHeroPanel
import io.github.ksvxydv.attendx.ui.components.DatePickerField
import io.github.ksvxydv.attendx.ui.components.StripeCard
import io.github.ksvxydv.attendx.ui.theme.AttendXMetricText
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
import kotlin.math.roundToInt

/** First-launch onboarding screen shown when no active semester is configured. */
@Composable
fun SemesterOnboardingScreen(
    uiState: SemesterUiState,
    onCreateSemester: (
        name: String,
        startEpochDay: Long,
        endEpochDay: Long,
        targetPercent: Int,
        excusedPolicy: ExcusedPolicy,
    ) -> Unit,
    onSelectExisting: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = AttendXThemeTokens.colors
    Surface(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        color = Color.Transparent,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CosmicHeroPanel {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White.copy(alpha = 0.08f),
                        contentColor = extColors.cyanHighlight,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    ) {
                        Icon(
                            imageVector = AttendXIcons.SubjectsOutlined,
                            contentDescription = null,
                            modifier = Modifier
                                .padding(12.dp)
                                .size(28.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Welcome to AttendX",
                            style = MaterialTheme.typography.headlineLarge,
                            color = extColors.heroContent,
                        )
                        Text(
                            text = "Set up your active semester to launch your command centre.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = extColors.heroMuted,
                        )
                    }
                }
            }

            if (uiState.semesters.isNotEmpty()) {
                Text(
                    text = "Existing Semesters",
                    style = MaterialTheme.typography.titleMedium,
                )
                uiState.semesters.forEach { semester ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectExisting(semester.id) },
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(
                                    text = semester.name,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = "${AttendXFormatters.formatEpochDay(semester.startDateEpochDay)} – ${AttendXFormatters.formatEpochDay(semester.endDateEpochDay)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = "Activate",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

                StripeCard {
                    SemesterFormFields(
                        initialSemester = null,
                        defaultTodayEpochDay = uiState.todayEpochDay,
                        submitLabel = "Start Semester",
                        onSubmit = { name, start, end, target, policy ->
                            onCreateSemester(name, start, end, target, policy)
                        },
                    )
                }
        }
    }
}

/** Modal bottom sheet for switching active semesters or creating/editing a semester. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SemesterSwitcherSheet(
    uiState: SemesterUiState,
    onDismiss: () -> Unit,
    onSwitchSemester: (String) -> Unit,
    onSaveSemester: (
        existingId: String?,
        name: String,
        startEpochDay: Long,
        endEpochDay: Long,
        targetPercent: Int,
        excusedPolicy: ExcusedPolicy,
        makeActive: Boolean,
    ) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editingSemester by remember { mutableStateOf<Semester?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    val extColors = AttendXThemeTokens.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (extColors.isDark) MaterialTheme.colorScheme.surfaceContainer else extColors.cardBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Semesters",
                    style = MaterialTheme.typography.titleLarge,
                )
                OutlinedButton(onClick = { showCreateDialog = true }) {
                    Icon(
                        imageVector = AttendXIcons.Plus,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("New Semester")
                }
            }

            uiState.semesters.forEach { semester ->
                val isActive = semester.id == uiState.activeSemester?.id
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (!isActive) {
                                onSwitchSemester(semester.id)
                            }
                            onDismiss()
                        },
                    colors = CardDefaults.cardColors(
                        containerColor = if (isActive) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (isActive) {
                                Icon(
                                    imageVector = AttendXIcons.CheckCircle,
                                    contentDescription = "Active",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Column {
                                Text(
                                    text = semester.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                                )
                                Text(
                                    text = "${AttendXFormatters.formatEpochDay(semester.startDateEpochDay)} – ${AttendXFormatters.formatEpochDay(semester.endDateEpochDay)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "Target ${semester.defaultTargetPercent}% · Excused: ${AttendXFormatters.excusedPolicyLabel(semester.excusedPolicy)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        IconButton(onClick = { editingSemester = semester }) {
                            Icon(
                                imageVector = AttendXIcons.Edit,
                                contentDescription = "Edit ${semester.name}",
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        SemesterEditorDialog(
            initialSemester = null,
            defaultTodayEpochDay = uiState.todayEpochDay,
            onDismiss = { showCreateDialog = false },
            onSave = { name, start, end, target, policy ->
                onSaveSemester(null, name, start, end, target, policy, true)
                showCreateDialog = false
            },
        )
    }

    editingSemester?.let { targetSemester ->
        SemesterEditorDialog(
            initialSemester = targetSemester,
            defaultTodayEpochDay = uiState.todayEpochDay,
            onDismiss = { editingSemester = null },
            onSave = { name, start, end, target, policy ->
                onSaveSemester(
                    targetSemester.id,
                    name,
                    start,
                    end,
                    target,
                    policy,
                    targetSemester.isActive,
                )
                editingSemester = null
            },
        )
    }
}

@Composable
private fun SemesterEditorDialog(
    initialSemester: Semester?,
    defaultTodayEpochDay: Long,
    onDismiss: () -> Unit,
    onSave: (
        name: String,
        startEpochDay: Long,
        endEpochDay: Long,
        targetPercent: Int,
        excusedPolicy: ExcusedPolicy,
    ) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (initialSemester == null) "New Semester" else "Edit Semester")
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                SemesterFormFields(
                    initialSemester = initialSemester,
                    defaultTodayEpochDay = defaultTodayEpochDay,
                    submitLabel = if (initialSemester == null) "Create Semester" else "Save Changes",
                    onSubmit = onSave,
                    onCancel = onDismiss,
                )
            }
        },
        confirmButton = {},
    )
}

@Composable
private fun SemesterFormFields(
    initialSemester: Semester?,
    defaultTodayEpochDay: Long,
    submitLabel: String,
    onSubmit: (
        name: String,
        startEpochDay: Long,
        endEpochDay: Long,
        targetPercent: Int,
        excusedPolicy: ExcusedPolicy,
    ) -> Unit,
    onCancel: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var name by rememberSaveable(initialSemester?.id) {
        mutableStateOf(initialSemester?.name ?: "")
    }
    var startEpochDay by rememberSaveable(initialSemester?.id) {
        mutableLongStateOf(initialSemester?.startDateEpochDay ?: defaultTodayEpochDay)
    }
    var endEpochDay by rememberSaveable(initialSemester?.id) {
        mutableLongStateOf(initialSemester?.endDateEpochDay ?: (defaultTodayEpochDay + 120L))
    }
    var targetPercent by rememberSaveable(initialSemester?.id) {
        mutableIntStateOf(initialSemester?.defaultTargetPercent ?: 75)
    }
    var excusedPolicy by rememberSaveable(initialSemester?.id) {
        mutableStateOf(initialSemester?.excusedPolicy ?: ExcusedPolicy.EXCLUDE)
    }

    var pickingStartDate by remember { mutableStateOf(false) }
    var pickingEndDate by remember { mutableStateOf(false) }
    var attemptedSubmit by remember { mutableStateOf(false) }

    val nameError = attemptedSubmit && name.trim().isEmpty()
    val dateOrderError = endEpochDay < startEpochDay

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            shape = RoundedCornerShape(8.dp),
            label = { Text("Semester Name") },
            placeholder = { Text("e.g., Spring 2026") },
            singleLine = true,
            isError = nameError,
            supportingText = if (nameError) {
                { Text("Enter a semester name") }
            } else {
                null
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DatePickerField(
                label = "Start Date",
                epochDay = startEpochDay,
                onClick = { pickingStartDate = true },
                modifier = Modifier.weight(1f),
            )
            DatePickerField(
                label = "End Date",
                epochDay = endEpochDay,
                onClick = { pickingEndDate = true },
                modifier = Modifier.weight(1f),
            )
        }

        if (dateOrderError) {
            Text(
                text = "End date must be on or after start date.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Default Target Attendance",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "$targetPercent%",
                    style = AttendXMetricText.Title,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = targetPercent.toFloat(),
                onValueChange = { targetPercent = it.roundToInt().coerceIn(1, 100) },
                valueRange = 1f..100f,
            )
        }

        Text(
            text = "Excused Leave Policy",
            style = MaterialTheme.typography.titleMedium,
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ExcusedPolicy.entries.forEach { policy ->
                val selected = excusedPolicy == policy
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { excusedPolicy = policy },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = { excusedPolicy = policy },
                        )
                        Column(modifier = Modifier.padding(start = 6.dp)) {
                            Text(
                                text = AttendXFormatters.excusedPolicyLabel(policy),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = AttendXFormatters.excusedPolicyDescription(policy),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (onCancel != null) {
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Cancel")
                }
            }
            Button(
                onClick = {
                    attemptedSubmit = true
                    if (name.trim().isNotEmpty() && endEpochDay >= startEpochDay) {
                        onSubmit(
                            name.trim(),
                            startEpochDay,
                            endEpochDay,
                            targetPercent,
                            excusedPolicy,
                        )
                    }
                },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 50.dp),
            ) {
                Text(submitLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    }

    if (pickingStartDate) {
        AttendXDatePickerDialog(
            initialEpochDay = startEpochDay,
            onDismiss = { pickingStartDate = false },
            onDateSelected = { picked ->
                startEpochDay = picked
                if (endEpochDay < picked) {
                    endEpochDay = picked
                }
                pickingStartDate = false
            },
        )
    }

    if (pickingEndDate) {
        AttendXDatePickerDialog(
            initialEpochDay = endEpochDay,
            onDismiss = { pickingEndDate = false },
            onDateSelected = { picked ->
                endEpochDay = picked
                pickingEndDate = false
            },
        )
    }
}
