package io.github.ksvxydv.bunkmath.ui.semester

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
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.ui.components.BunkMathAlertDialog
import io.github.ksvxydv.bunkmath.ui.components.BunkMathDatePickerDialog
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.BunkMathModalBottomSheet
import io.github.ksvxydv.bunkmath.ui.components.CosmicHeroPanel
import io.github.ksvxydv.bunkmath.ui.components.DatePickerField
import io.github.ksvxydv.bunkmath.ui.components.StripeCard
import io.github.ksvxydv.bunkmath.ui.components.motion.MaskedReveal
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmButton
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmState
import io.github.ksvxydv.bunkmath.ui.components.motion.VelocityTiltSlider
import io.github.ksvxydv.bunkmath.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import kotlinx.coroutines.delay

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
    val extColors = BunkMathThemeTokens.colors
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
            MaskedReveal(replayKey = "onboarding_hero") {
                CosmicHeroPanel {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (extColors.isDark) {
                                Color.White.copy(alpha = 0.08f)
                            } else {
                                Color(0xFFF1F3F6)
                            },
                            contentColor = if (extColors.isDark) {
                                extColors.cyanHighlight
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (extColors.isDark) {
                                    Color.White.copy(alpha = 0.14f)
                                } else {
                                    Color(0xFFE2E8F0)
                                },
                            ),
                        ) {
                            Icon(
                                imageVector = BunkMathIcons.SubjectsOutlined,
                                contentDescription = null,
                                modifier = Modifier
                                    .padding(12.dp)
                                    .size(28.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Welcome to BunkMath",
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
                                    text = "${BunkMathFormatters.formatEpochDay(semester.startDateEpochDay)} – ${BunkMathFormatters.formatEpochDay(semester.endDateEpochDay)}",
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
    var editingSemesterId by rememberSaveable { mutableStateOf<String?>(null) }
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    val editingSemester = editingSemesterId?.let { id -> uiState.semesters.firstOrNull { it.id == id } }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Semesters",
                    style = MaterialTheme.typography.titleLarge,
                )
                OutlinedButton(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(
                        imageVector = BunkMathIcons.Plus,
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
                                    imageVector = BunkMathIcons.CheckCircle,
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
                                    text = "${BunkMathFormatters.formatEpochDay(semester.startDateEpochDay)} – ${BunkMathFormatters.formatEpochDay(semester.endDateEpochDay)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "Target ${semester.defaultTargetPercent}% · Excused: ${BunkMathFormatters.excusedPolicyLabel(semester.excusedPolicy)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        IconButton(onClick = { editingSemesterId = semester.id }) {
                            Icon(
                                imageVector = BunkMathIcons.Edit,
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
            },
        )
    }

    editingSemester?.let { targetSemester ->
        SemesterEditorDialog(
            initialSemester = targetSemester,
            defaultTodayEpochDay = uiState.todayEpochDay,
            onDismiss = { editingSemesterId = null },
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
    BunkMathAlertDialog(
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
                    onConfirmedDismiss = onDismiss,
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
    onConfirmedDismiss: (() -> Unit)? = null,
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

    var pickingStartDate by rememberSaveable(initialSemester?.id) { mutableStateOf(false) }
    var pickingEndDate by rememberSaveable(initialSemester?.id) { mutableStateOf(false) }
    var attemptedSubmit by rememberSaveable(initialSemester?.id) { mutableStateOf(false) }
    var saveState by remember { mutableStateOf(PulseConfirmState.IDLE) }
    val reducedMotion = rememberReducedMotion()

    LaunchedEffect(saveState) {
        if (saveState == PulseConfirmState.CONFIRMED && onConfirmedDismiss != null) {
            delay(if (reducedMotion) 140L else 420L)
            onConfirmedDismiss()
        }
    }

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
                    style = BunkMathMetricText.Title,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            VelocityTiltSlider(
                value = targetPercent,
                onValueChange = { targetPercent = it.coerceIn(1, 100) },
                valueRange = 1..100,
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
                                text = BunkMathFormatters.excusedPolicyLabel(policy),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = BunkMathFormatters.excusedPolicyDescription(policy),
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
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text("Cancel")
                }
            }
            PulseConfirmButton(
                text = submitLabel,
                confirmedText = "Saved",
                state = saveState,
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
                        if (onConfirmedDismiss != null) {
                            saveState = PulseConfirmState.CONFIRMED
                        }
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 50.dp),
            )
        }
    }

    if (pickingStartDate) {
        BunkMathDatePickerDialog(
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
        BunkMathDatePickerDialog(
            initialEpochDay = endEpochDay,
            onDismiss = { pickingEndDate = false },
            onDateSelected = { picked ->
                endEpochDay = picked
                pickingEndDate = false
            },
        )
    }
}
