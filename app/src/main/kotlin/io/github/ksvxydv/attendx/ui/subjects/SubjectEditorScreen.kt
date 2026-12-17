package io.github.ksvxydv.attendx.ui.subjects

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ksvxydv.attendx.domain.model.ComponentType
import io.github.ksvxydv.attendx.ui.components.AttendXFormatters
import io.github.ksvxydv.attendx.ui.components.AttendXIcons
import io.github.ksvxydv.attendx.ui.components.ComponentShortBadge
import io.github.ksvxydv.attendx.ui.components.IntegerOutlinedField
import io.github.ksvxydv.attendx.ui.components.StripeCard
import io.github.ksvxydv.attendx.ui.components.SubjectColorPalette
import io.github.ksvxydv.attendx.ui.components.motion.BlurCrossfadeIcon
import io.github.ksvxydv.attendx.ui.components.motion.PulseConfirmButton
import io.github.ksvxydv.attendx.ui.components.motion.PulseConfirmState
import io.github.ksvxydv.attendx.ui.components.motion.SquashSwitch
import io.github.ksvxydv.attendx.ui.components.motion.VelocityTiltSlider
import io.github.ksvxydv.attendx.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.attendx.ui.theme.AttendXMetricText
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
import kotlinx.coroutines.delay

/** Add/Edit Subject screen supporting color tag, meeting URL, target override, and baselines. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubjectEditorScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SubjectEditorViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    if (uiState.isLoading) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val semester = uiState.activeSemester ?: return
    val existing = uiState.existingSubject
    val extColors = AttendXThemeTokens.colors

    var initializedForKey by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var instructor by remember { mutableStateOf("") }
    var meetingUrl by remember { mutableStateOf("") }
    var colorArgb by remember { mutableLongStateOf(uiState.defaultColorArgb) }
    var useCustomTarget by remember { mutableStateOf(false) }
    var targetPercent by remember { mutableIntStateOf(semester.defaultTargetPercent) }
    val attendedInputs = remember { mutableStateMapOf<ComponentType, String>() }
    val totalInputs = remember { mutableStateMapOf<ComponentType, String>() }
    var attemptedSubmit by remember { mutableStateOf(false) }
    var saveState by remember { mutableStateOf(PulseConfirmState.IDLE) }
    val reducedMotion = rememberReducedMotion()

    LaunchedEffect(saveState) {
        if (saveState == PulseConfirmState.CONFIRMED) {
            delay(if (reducedMotion) 140L else 480L)
            onNavigateBack()
        }
    }

    val initKey = existing?.id ?: "new"
    LaunchedEffect(initKey, uiState.existingBaselines.size) {
        if (initializedForKey != initKey) {
            name = existing?.name ?: ""
            code = existing?.code ?: ""
            instructor = existing?.instructorName ?: ""
            meetingUrl = existing?.meetingUrl ?: ""
            colorArgb = existing?.colorArgb ?: uiState.defaultColorArgb
            useCustomTarget = existing?.targetPercentOverride != null
            targetPercent = existing?.targetPercentOverride ?: semester.defaultTargetPercent
            ComponentType.entries.forEach { type ->
                val baseline = uiState.existingBaselines[type]
                attendedInputs[type] = baseline?.attendedUnits?.toString() ?: ""
                totalInputs[type] = baseline?.totalUnits?.toString() ?: ""
            }
            initializedForKey = initKey
        }
    }

    val nameError = attemptedSubmit && name.trim().isEmpty()
    val baselineErrors = ComponentType.entries.associateWith { type ->
        val attended = attendedInputs[type]?.toIntOrNull() ?: 0
        val total = totalInputs[type]?.toIntOrNull() ?: 0
        total < attended
    }
    val hasBaselineError = baselineErrors.values.any { it }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            shape = RoundedCornerShape(8.dp),
            label = { Text("Subject Name *") },
            placeholder = { Text("e.g., Operating Systems") },
            singleLine = true,
            isError = nameError,
            supportingText = if (nameError) {
                { Text("Subject name is required") }
            } else {
                null
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = code,
                onValueChange = { code = it },
                shape = RoundedCornerShape(8.dp),
                label = { Text("Course Code") },
                placeholder = { Text("CS301") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = instructor,
                onValueChange = { instructor = it },
                shape = RoundedCornerShape(8.dp),
                label = { Text("Instructor") },
                singleLine = true,
                modifier = Modifier.weight(1.3f),
            )
        }

        OutlinedTextField(
            value = meetingUrl,
            onValueChange = { meetingUrl = it },
            shape = RoundedCornerShape(8.dp),
            label = { Text("Meeting URL (optional)") },
            placeholder = { Text("https://meet.google.com/...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Color Tag",
                style = MaterialTheme.typography.titleMedium,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SubjectColorPalette.forEach { swatch ->
                    val selected = colorArgb == swatch
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable { colorArgb = swatch },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(swatch))
                                .then(
                                    if (selected) {
                                        Modifier.border(
                                            width = 3.dp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            shape = CircleShape,
                                        )
                                    } else {
                                        Modifier
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = AttendXIcons.Check,
                                    contentDescription = "Selected color",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        StripeCard(
            modifier = Modifier.animateContentSize(
                animationSpec = if (reducedMotion) {
                    tween(durationMillis = 120)
                } else {
                    spring(dampingRatio = 0.8f, stiffness = 380f)
                },
            ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Custom Target Percentage",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = if (useCustomTarget) {
                                "Overrides semester default (${semester.defaultTargetPercent}%)"
                            } else {
                                "Using semester default (${semester.defaultTargetPercent}%)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = extColors.muted,
                        )
                    }
                    SquashSwitch(
                        checked = useCustomTarget,
                        onCheckedChange = { useCustomTarget = it },
                    )
                }

                AnimatedVisibility(
                    visible = useCustomTarget,
                    enter = if (reducedMotion) {
                        fadeIn(tween(120))
                    } else {
                        fadeIn(tween(durationMillis = 180, delayMillis = 60)) +
                            slideInVertically(tween(durationMillis = 180, delayMillis = 60)) { 12 }
                    },
                    exit = fadeOut(tween(durationMillis = 100)),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Target",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "$targetPercent%",
                                style = AttendXMetricText.Title,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        VelocityTiltSlider(
                            value = targetPercent,
                            onValueChange = { targetPercent = it.coerceIn(1, 100) },
                            valueRange = 1..100,
                        )
                    }
                }
            }
        }

        StripeCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Mid-Semester Baseline (Optional)",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Enter classes attended and total classes held before you started tracking in AttendX.",
                    style = MaterialTheme.typography.bodySmall,
                    color = extColors.muted,
                )

                ComponentType.entries.forEach { type ->
                    val hasError = baselineErrors[type] == true
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ComponentShortBadge(componentType = type)
                            Text(
                                text = AttendXFormatters.componentLabel(type),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            IntegerOutlinedField(
                                value = attendedInputs[type].orEmpty(),
                                onValueChange = { attendedInputs[type] = it },
                                label = "Attended classes",
                                isError = hasError,
                                modifier = Modifier.weight(1f),
                            )
                            IntegerOutlinedField(
                                value = totalInputs[type].orEmpty(),
                                onValueChange = { totalInputs[type] = it },
                                label = "Total classes",
                                isError = hasError,
                                supportingText = if (hasError) "Must be ≥ attended" else null,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        if (existing != null) {
            OutlinedButton(
                onClick = { viewModel.toggleArchive(onNavigateBack) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, extColors.border),
            ) {
                BlurCrossfadeIcon(
                    targetState = existing.isArchived,
                    contentDescription = null,
                    iconSize = 18.dp,
                    iconProvider = { archived ->
                        if (archived) AttendXIcons.Unarchive else AttendXIcons.Archive
                    },
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = if (existing.isArchived) "Unarchive Subject" else "Archive Subject",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = onNavigateBack,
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
                text = if (existing == null) "Save Subject" else "Update Subject",
                confirmedText = if (existing == null) "Saved" else "Updated",
                state = saveState,
                onClick = {
                    attemptedSubmit = true
                    if (name.trim().isNotEmpty() && !hasBaselineError) {
                        saveState = PulseConfirmState.SAVING
                        val baselineMap = ComponentType.entries.associateWith { type ->
                            val attended = attendedInputs[type]?.toIntOrNull() ?: 0
                            val total = totalInputs[type]?.toIntOrNull() ?: 0
                            attended to total
                        }
                        viewModel.saveSubject(
                            name = name,
                            code = code,
                            instructorName = instructor,
                            meetingUrl = meetingUrl,
                            colorArgb = colorArgb,
                            targetPercentOverride = if (useCustomTarget) targetPercent else null,
                            baselines = baselineMap,
                            onSaved = { saveState = PulseConfirmState.CONFIRMED },
                        )
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 50.dp),
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}
