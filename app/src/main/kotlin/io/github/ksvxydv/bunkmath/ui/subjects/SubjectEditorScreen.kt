package io.github.ksvxydv.bunkmath.ui.subjects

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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ksvxydv.bunkmath.domain.MeetingUrlParser
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.ComponentShortBadge
import io.github.ksvxydv.bunkmath.ui.components.IntegerOutlinedField
import io.github.ksvxydv.bunkmath.ui.components.StripeCard
import io.github.ksvxydv.bunkmath.ui.components.SubjectColorPalette
import io.github.ksvxydv.bunkmath.ui.components.motion.BlurCrossfadeIcon
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmButton
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmState
import io.github.ksvxydv.bunkmath.ui.components.motion.SquashSwitch
import io.github.ksvxydv.bunkmath.ui.components.motion.VelocityTiltSlider
import io.github.ksvxydv.bunkmath.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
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
    val extColors = BunkMathThemeTokens.colors
    val snackbarHostState = remember { SnackbarHostState() }

    val initKey = existing?.id ?: "new"
    var initializedForKey by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable(initKey) { mutableStateOf("") }
    var code by rememberSaveable(initKey) { mutableStateOf("") }
    var instructor by rememberSaveable(initKey) { mutableStateOf("") }
    var meetingUrl by rememberSaveable(initKey) { mutableStateOf("") }
    var meetingUrlError by rememberSaveable(initKey) { mutableStateOf<String?>(null) }
    var colorArgb by rememberSaveable(initKey) { mutableLongStateOf(uiState.defaultColorArgb) }
    var useCustomTarget by rememberSaveable(initKey) { mutableStateOf(false) }
    var targetPercent by rememberSaveable(initKey) { mutableIntStateOf(semester.defaultTargetPercent) }
    val attendedInputs = rememberComponentInputMap(initKey)
    val totalInputs = rememberComponentInputMap(initKey)
    var attemptedSubmit by rememberSaveable(initKey) { mutableStateOf(false) }
    var saveState by remember { mutableStateOf(PulseConfirmState.IDLE) }
    val reducedMotion = rememberReducedMotion()

    LaunchedEffect(viewModel) {
        viewModel.errorEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(saveState) {
        if (saveState == PulseConfirmState.CONFIRMED) {
            delay(if (reducedMotion) 140L else 480L)
            onNavigateBack()
        }
    }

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

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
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
            onValueChange = {
                meetingUrl = it
                meetingUrlError = null
            },
            shape = RoundedCornerShape(8.dp),
            label = { Text("Meeting URL (optional)") },
            placeholder = { Text("https://meet.google.com/...") },
            singleLine = true,
            isError = meetingUrlError != null,
            supportingText = meetingUrlError?.let { errorText ->
                { Text(errorText) }
            },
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
                                    imageVector = BunkMathIcons.Check,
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
                    text = "Enter classes attended and total classes held before you started tracking in BunkMath.",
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
                                text = BunkMathFormatters.componentLabel(type),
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
                        if (archived) BunkMathIcons.Unarchive else BunkMathIcons.Archive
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
                enabled = !uiState.isSaving,
                onClick = {
                    attemptedSubmit = true
                    val trimmedMeetingUrl = meetingUrl.trim()
                    val invalidMeetingUrl = trimmedMeetingUrl.isNotEmpty() &&
                        MeetingUrlParser.parse(trimmedMeetingUrl) == null
                    meetingUrlError = if (invalidMeetingUrl) {
                        SubjectEditorViewModel.INVALID_MEETING_URL_ERROR
                    } else {
                        null
                    }
                    if (!uiState.isSaving && name.trim().isNotEmpty() && !hasBaselineError && !invalidMeetingUrl) {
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
                            onError = { message ->
                                if (message == SubjectEditorViewModel.INVALID_MEETING_URL_ERROR) {
                                    meetingUrlError = message
                                }
                                saveState = PulseConfirmState.IDLE
                            },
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
}

@Composable
private fun rememberComponentInputMap(key: String): SnapshotStateMap<ComponentType, String> =
    rememberSaveable(
        key,
        saver = listSaver(
            save = { map -> ComponentType.entries.map { type -> map[type] ?: "" } },
            restore = { saved ->
                mutableStateMapOf<ComponentType, String>().apply {
                    ComponentType.entries.forEachIndexed { index, type ->
                        put(type, saved.getOrElse(index) { "" })
                    }
                }
            },
        ),
    ) {
        mutableStateMapOf()
    }
