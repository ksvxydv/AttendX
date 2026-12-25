package io.github.ksvxydv.bunkmath.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.domain.AttendanceStanding
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.ui.components.motion.FocusStageObserver
import io.github.ksvxydv.bunkmath.ui.components.motion.GlidingSegmentedControl
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmButton
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmState
import io.github.ksvxydv.bunkmath.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import io.github.ksvxydv.bunkmath.ui.theme.CosmosPureWhite
import io.github.ksvxydv.bunkmath.ui.theme.LightFabBorder
import io.github.ksvxydv.bunkmath.ui.theme.LightHeroInk
import kotlinx.coroutines.delay

/** Curated high-contrast subject accent colors persisted as ARGB longs. */
val SubjectColorPalette: List<Long> = listOf(
    0xFF38BDF8,
    0xFF6366F1,
    0xFF8B7BFF,
    0xFF34D399,
    0xFF2E7D32,
    0xFF0288D1,
    0xFFEE3028,
    0xFFEF6C00,
    0xFFD84315,
    0xFFAD1457,
    0xFF6A1B9A,
    0xFF0F1011,
)

/**
 * Translucent cosmic glass card (Dark Mode) / Cosmos Studio architectural frame (Light Mode).
 * Uses `8.dp` (`rounded.md`), subtle `1.dp` border, and `20.dp` inner padding from `design.md`.
 */
@Composable
fun StripeCard(
    modifier: Modifier = Modifier,
    containerColor: Color = BunkMathThemeTokens.colors.cardBackground,
    borderColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val extColors = BunkMathThemeTokens.colors
    val borderStroke = if (borderColor != null) {
        BorderStroke(1.dp, borderColor)
    } else if (extColors.isDark) {
        BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.14f),
                    Color.White.copy(alpha = 0.09f),
                ),
            ),
        )
    } else {
        BorderStroke(1.dp, extColors.border)
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = borderStroke,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content,
        )
    }
}

/** Compact L / T / P component chip, appending a multiplier only when count > 1. */
@Composable
fun ComponentShortBadge(
    componentType: ComponentType,
    count: Int = 1,
    modifier: Modifier = Modifier,
) {
    val extColors = BunkMathThemeTokens.colors
    val label = buildString {
        append(BunkMathFormatters.componentShortLabel(componentType))
        if (count > 1) {
            append(" · ×$count")
        }
    }
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = extColors.subtleSurface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, extColors.border),
    ) {
        Text(
            text = label,
            style = BunkMathMetricText.Code,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
        )
    }
}

/**
 * Shared 4-pill status selector for marking or clearing an attendance occurrence.
 * Tapping the active pill unmarks the occurrence instead of writing an UNMARKED row.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AttendanceStatusPills(
    selectedStatus: AttendanceStatus?,
    onSelectStatus: (AttendanceStatus) -> Unit,
    onClearStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColors = BunkMathThemeTokens.statusColors
    val extColors = BunkMathThemeTokens.colors

    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AttendanceStatus.entries.forEach { status ->
            val isSelected = selectedStatus == status
            val selectedContainerColor = when (status) {
                AttendanceStatus.PRESENT -> statusColors.presentFill
                AttendanceStatus.ABSENT -> statusColors.absentFill
                AttendanceStatus.CANCELLED -> statusColors.cancelledFill
                AttendanceStatus.EXCUSED -> statusColors.excusedFill
            }
            val selectedLabelColor = when (status) {
                AttendanceStatus.PRESENT -> statusColors.onPresentFilled
                AttendanceStatus.ABSENT -> statusColors.onAbsentFilled
                AttendanceStatus.CANCELLED -> statusColors.onCancelledFilled
                AttendanceStatus.EXCUSED -> statusColors.onExcusedFilled
            }

            FilterChip(
                selected = isSelected,
                onClick = {
                    if (isSelected) onClearStatus() else onSelectStatus(status)
                },
                shape = CircleShape,
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = isSelected,
                    borderColor = extColors.border,
                    selectedBorderColor = selectedContainerColor,
                ),
                label = {
                    Text(
                        text = BunkMathFormatters.statusLabel(status),
                        style = MaterialTheme.typography.labelSmall,
                    )
                },
                leadingIcon = if (isSelected) {
                    {
                        Icon(
                            imageVector = BunkMathIcons.Check,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                } else {
                    null
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = extColors.subtleSurface,
                    labelColor = MaterialTheme.colorScheme.onSurface,
                    selectedContainerColor = selectedContainerColor,
                    selectedLabelColor = selectedLabelColor,
                    selectedLeadingIconColor = selectedLabelColor,
                ),
            )
        }
    }
}

/**
 * Live safe-skip or recovery badge driven strictly by a domain [AttendanceStanding].
 */
@Composable
fun StandingBadge(
    standing: AttendanceStanding,
    modifier: Modifier = Modifier,
    onDarkHero: Boolean = false,
) {
    val statusColors = BunkMathThemeTokens.statusColors
    val extColors = BunkMathThemeTokens.colors

    val (label, containerColor, contentColor) = when (standing) {
        is AttendanceStanding.Safe -> {
            val text = if (standing.canSkipUnits > 0L) {
                "Safe · can skip ${standing.canSkipUnits}"
            } else {
                "On track · 0 skip"
            }
            if (onDarkHero && !extColors.isDark) {
                Triple(text, Color(0x3310B981), Color(0xFF6EE7B7))
            } else {
                Triple(text, statusColors.presentSoftContainer, statusColors.onPresentSoft)
            }
        }
        is AttendanceStanding.MustAttend -> {
            val text = "Attend next ${standing.mustAttendUnits}"
            if (onDarkHero && !extColors.isDark) {
                Triple(text, Color(0x33EE3028), Color(0xFFFF8A80))
            } else {
                Triple(text, statusColors.absentSoftContainer, statusColors.onAbsentSoft)
            }
        }
        AttendanceStanding.ImpossibleToRecover -> {
            if (onDarkHero && !extColors.isDark) {
                Triple("Target unreachable", Color(0x33EE3028), Color(0xFFFF8A80))
            } else {
                Triple("Target unreachable", statusColors.absentSoftContainer, statusColors.onAbsentSoft)
            }
        }
        AttendanceStanding.NoClasses -> {
            if (onDarkHero && !extColors.isDark) {
                Triple("No classes", Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.72f))
            } else if (!extColors.isDark) {
                Triple("No classes", Color(0xFFF2F2F4), Color(0xFF525256))
            } else {
                Triple("No classes", extColors.subtleSurface, extColors.muted)
            }
        }
    }

    val badgeBorderColor = if (!extColors.isDark && standing == AttendanceStanding.NoClasses) {
        Color(0xFFD4D4D8)
    } else {
        contentColor.copy(alpha = 0.28f)
    }

    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, badgeBorderColor),
    ) {
        Text(
            text = label,
            style = BunkMathMetricText.Code,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/** Theme-harmonized compact FAB: tactile white surface in Light Mode, high-contrast in Obsidian Dark. */
@Composable
fun BunkMathFloatingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val isDark = BunkMathThemeTokens.colors.isDark
    if (isDark) {
        FloatingActionButton(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(8.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            elevation = FloatingActionButtonDefaults.elevation(
                defaultElevation = 0.dp,
                pressedElevation = 0.dp,
            ),
            content = content,
        )
    } else {
        Surface(
            onClick = onClick,
            modifier = modifier.size(56.dp),
            shape = RoundedCornerShape(14.dp),
            color = CosmosPureWhite,
            contentColor = LightHeroInk,
            border = BorderStroke(1.dp, LightFabBorder),
            shadowElevation = 4.dp,
            tonalElevation = 0.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                content()
            }
        }
    }
}

/** Theme-harmonized extended FAB: tactile white pill in Light Mode, high-contrast in Obsidian Dark. */
@Composable
fun BunkMathExtendedFloatingActionButton(
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    text: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = BunkMathThemeTokens.colors.isDark
    if (isDark) {
        ExtendedFloatingActionButton(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(8.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            elevation = FloatingActionButtonDefaults.elevation(
                defaultElevation = 0.dp,
                pressedElevation = 0.dp,
            ),
            icon = icon,
            text = text,
        )
    } else {
        Surface(
            onClick = onClick,
            modifier = modifier.heightIn(min = 56.dp),
            shape = RoundedCornerShape(14.dp),
            color = CosmosPureWhite,
            contentColor = LightHeroInk,
            border = BorderStroke(1.dp, LightFabBorder),
            shadowElevation = 4.dp,
            tonalElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                icon()
                text()
            }
        }
    }
}

/**
 * Shared modal bottom sheet locked to a single expanded anchor, bounded below the status bar,
 * shielded from upward overscroll deltas so pulling upward never oscillates, and staging focus
 * via a smoothly animated scrim (`0 -> 0.45f` Light / `0 -> 0.65f` Dark) and backdrop step-back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BunkMathModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    FocusStageObserver(active = true)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val extColors = BunkMathThemeTokens.colors
    val reducedMotion = rememberReducedMotion()
    val targetScrimAlpha = if (extColors.isDark) 0.65f else 0.45f
    val scrimAlpha = remember { Animatable(0f) }

    LaunchedEffect(targetScrimAlpha, reducedMotion) {
        if (reducedMotion) {
            scrimAlpha.animateTo(targetScrimAlpha, tween(durationMillis = 120))
        } else {
            scrimAlpha.animateTo(
                targetValue = targetScrimAlpha,
                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
            )
        }
    }

    val maxSheetHeight = LocalConfiguration.current.screenHeightDp.dp * 0.88f
    val upwardScrollBlocker = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                return if (available.y < 0f && source == NestedScrollSource.UserInput) {
                    Offset(0f, available.y)
                } else {
                    Offset.Zero
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        modifier = modifier.statusBarsPadding(),
        contentWindowInsets = { WindowInsets.navigationBars },
        scrimColor = Color.Black.copy(alpha = scrimAlpha.value),
        containerColor = if (extColors.isDark) MaterialTheme.colorScheme.surfaceContainer else extColors.cardBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight)
                .nestedScroll(upwardScrollBlocker),
            content = content,
        )
    }
}

/**
 * Shared modal bottom sheet for logging an unscheduled extra class (`slotId == null`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtraClassBottomSheet(
    subjects: List<Subject>,
    epochDay: Long,
    onDismiss: () -> Unit,
    onSave: (
        subjectId: String,
        componentType: ComponentType,
        units: Int,
        status: AttendanceStatus,
        note: String?,
    ) -> Unit,
) {
    var selectedSubjectId by rememberSaveable { mutableStateOf(subjects.firstOrNull()?.id) }
    val selectedSubject = subjects.firstOrNull { it.id == selectedSubjectId } ?: subjects.firstOrNull()
    var subjectMenuExpanded by remember { mutableStateOf(false) }
    var componentType by rememberSaveable { mutableStateOf(ComponentType.LECTURE) }
    var units by rememberSaveable { mutableIntStateOf(ComponentType.LECTURE.defaultUnits) }
    var status by rememberSaveable { mutableStateOf(AttendanceStatus.PRESENT) }
    var note by rememberSaveable { mutableStateOf("") }
    var saveState by remember { mutableStateOf(PulseConfirmState.IDLE) }
    val reducedMotion = rememberReducedMotion()
    val extColors = BunkMathThemeTokens.colors

    LaunchedEffect(saveState) {
        if (saveState == PulseConfirmState.CONFIRMED) {
            delay(if (reducedMotion) 140L else 420L)
            onDismiss()
        }
    }

    BunkMathModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Add Extra Class",
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = BunkMathFormatters.formatWeekdayDate(epochDay),
                style = MaterialTheme.typography.bodyMedium,
                color = extColors.muted,
            )

            if (subjects.isEmpty()) {
                Text(
                    text = "Add at least one active subject before logging an extra class.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp),
                ) {
                    Text("Close")
                }
            } else {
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
                    text = "Component",
                    style = MaterialTheme.typography.labelMedium,
                )
                GlidingSegmentedControl(
                    options = ComponentType.entries,
                    selectedIndex = ComponentType.entries.indexOf(componentType),
                    onSelect = { _, type ->
                        componentType = type
                        units = type.defaultUnits
                    },
                    labelProvider = { BunkMathFormatters.componentLabel(it) },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Classes",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(1, 2, 3).forEach { quickUnit ->
                            val selected = units == quickUnit
                            FilterChip(
                                selected = selected,
                                onClick = { units = quickUnit },
                                shape = CircleShape,
                                label = {
                                    Text(
                                        text = "$quickUnit",
                                        style = BunkMathMetricText.Code,
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = extColors.subtleSurface,
                                    labelColor = MaterialTheme.colorScheme.onSurface,
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = extColors.border,
                                    selectedBorderColor = MaterialTheme.colorScheme.primary,
                                ),
                            )
                        }
                        IconButton(
                            onClick = { if (units > 1) units-- },
                            enabled = units > 1,
                        ) {
                            Icon(BunkMathIcons.Minus, contentDescription = "Decrease classes")
                        }
                        Text(
                            text = "$units",
                            style = BunkMathMetricText.Title,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        IconButton(onClick = { if (units < 10) units++ }) {
                            Icon(BunkMathIcons.Plus, contentDescription = "Increase classes")
                        }
                    }
                }

                Text(
                    text = "Status",
                    style = MaterialTheme.typography.labelMedium,
                )
                AttendanceStatusPills(
                    selectedStatus = status,
                    onSelectStatus = { status = it },
                    onClearStatus = { /* Extra class requires an initial status */ },
                )

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    shape = RoundedCornerShape(8.dp),
                    label = { Text("Note (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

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
                        text = "Save Class",
                        confirmedText = "Saved",
                        state = saveState,
                        enabled = selectedSubject != null,
                        onClick = {
                            val chosen = selectedSubject ?: return@PulseConfirmButton
                            onSave(
                                chosen.id,
                                componentType,
                                units,
                                status,
                                note.trim().ifEmpty { null },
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
    }
}

/** Shared Material 3 AlertDialog that participates in [FocusStageObserver] backdrop step-back. */
@Composable
fun BunkMathAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    FocusStageObserver(active = true)
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier,
        dismissButton = dismissButton,
        title = title,
        text = text,
    )
}

/** Material 3 DatePickerDialog returning a UTC-aligned calendar epochDay. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BunkMathDatePickerDialog(
    initialEpochDay: Long,
    onDismiss: () -> Unit,
    onDateSelected: (Long) -> Unit,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = BunkMathFormatters.epochDayToUtcMillis(initialEpochDay),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) {
                        onDateSelected(BunkMathFormatters.utcMillisToEpochDay(millis))
                    } else {
                        onDismiss()
                    }
                },
            ) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    ) {
        DatePicker(state = state)
    }
}

/** Material 3 TimePicker wrapped in an AlertDialog returning minutes from midnight (`0..1439`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BunkMathTimePickerDialog(
    title: String,
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onTimeSelected: (Int) -> Unit,
) {
    val clamped = initialMinutes.coerceIn(0, 1439)
    val state = rememberTimePickerState(
        initialHour = clamped / 60,
        initialMinute = clamped % 60,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                TimePicker(state = state)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onTimeSelected(state.hour * 60 + state.minute) },
            ) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

/** Clickable date summary field for forms using 8dp radius and 1dp subtle border. */
@Composable
fun DatePickerField(
    label: String,
    epochDay: Long,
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
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = extColors.muted,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = BunkMathFormatters.formatEpochDay(epochDay),
                style = BunkMathMetricText.Body,
            )
        }
    }
}

/** Integer input helper that filters non-digit characters safely. */
@Composable
fun IntegerOutlinedField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    supportingText: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { raw ->
            if (raw.all { it.isDigit() } && raw.length <= 4) {
                onValueChange(raw)
            }
        },
        shape = RoundedCornerShape(8.dp),
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        supportingText = supportingText?.let { msg -> { Text(msg) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
