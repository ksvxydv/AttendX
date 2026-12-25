package io.github.ksvxydv.bunkmath.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.ksvxydv.bunkmath.ui.components.BunkMathAlertDialog
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.StripeCard
import io.github.ksvxydv.bunkmath.ui.components.rememberCurrentDarkMix
import io.github.ksvxydv.bunkmath.ui.components.motion.BlurCrossfadeIcon
import io.github.ksvxydv.bunkmath.ui.components.motion.EclipseAppearanceControl
import io.github.ksvxydv.bunkmath.ui.components.motion.EclipseCelestialGlyph
import io.github.ksvxydv.bunkmath.ui.components.motion.GlidingSegmentedControl
import io.github.ksvxydv.bunkmath.ui.components.motion.HoldToConfirmButton
import io.github.ksvxydv.bunkmath.ui.components.motion.MorphingProgressButton
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmButton
import io.github.ksvxydv.bunkmath.ui.components.motion.PulseConfirmState
import io.github.ksvxydv.bunkmath.ui.components.motion.SquashSwitch
import io.github.ksvxydv.bunkmath.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.bunkmath.ui.components.motion.rubberBandOverscroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ksvxydv.bunkmath.BuildConfig
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.platform.widget.AttendanceWidget
import io.github.ksvxydv.bunkmath.platform.widget.AttendanceWidgetReceiver
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import io.github.ksvxydv.bunkmath.ui.theme.CosmosPureWhite
import io.github.ksvxydv.bunkmath.ui.theme.LightHeroBorder
import io.github.ksvxydv.bunkmath.ui.theme.LightObsidianInk
import kotlinx.coroutines.launch

/** Settings screen hosting theme selector, semester switching, reminders, widget controls, and backups. */
@Composable
fun SettingsScreen(
    activeSemester: Semester? = null,
    onOpenSemesterSwitcher: () -> Unit = {},
    onOpenShowcase: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val reducedMotion = rememberReducedMotion()
    var widgetStatusNote by remember { mutableStateOf<String?>(null) }
    var refreshState by remember { mutableStateOf(PulseConfirmState.IDLE) }
    var backupDetailsExpanded by rememberSaveable { mutableStateOf(false) }
    var widgetDetailsExpanded by rememberSaveable { mutableStateOf(false) }
    var byokDraftKey by rememberSaveable { mutableStateOf("") }
    var byokExpanded by rememberSaveable { mutableStateOf(false) }
    val extColors = BunkMathThemeTokens.colors
    val darkMix = rememberCurrentDarkMix()

    LaunchedEffect(viewModel) {
        viewModel.errorEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.markNotificationPromptShown()
        viewModel.refreshSystemStatus(reschedule = true)
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackupToUri(uri)
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.prepareImportFromUri(uri)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemStatus(reschedule = true)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .rubberBandOverscroll(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "appearance") {
                StripeCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            EclipseCelestialGlyph(
                                darkMix = darkMix,
                                size = 24.dp,
                            )
                            Column {
                                Text(
                                    text = "Appearance",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = "Cosmic dark command centre or Cosmos Studio light",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extColors.muted,
                                )
                            }
                        }
                        EclipseAppearanceControl(
                            themeMode = uiState.themeMode,
                            systemDark = isSystemInDarkTheme(),
                            onCommitThemeMode = viewModel::setThemeMode,
                        )
                    }
                }
            }

            item(key = "lab_weightage") {
                StripeCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = BunkMathIcons.TimetableOutlined,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column {
                                Text(
                                    text = "Default Lab Weightage",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = "Default classes per newly added Practical / Lab slot. Existing slots and history are unaffected.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extColors.muted,
                                )
                            }
                        }
                        GlidingSegmentedControl(
                            options = listOf(1, 2),
                            selectedIndex = if (uiState.defaultLabUnits == 2) 1 else 0,
                            onSelect = { _, units -> viewModel.setDefaultLabUnits(units) },
                            labelProvider = { units ->
                                if (units == 1) "1 class" else "2 classes"
                            },
                        )
                    }
                }
            }

            if (activeSemester != null) {
                item(key = "active_semester") {
                    StripeCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = BunkMathIcons.SubjectsOutlined,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column {
                                    Text(
                                        text = "Active Semester",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extColors.muted,
                                    )
                                    Text(
                                        text = activeSemester.name,
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                }
                            }
                            Text(
                                text = "${BunkMathFormatters.formatEpochDay(activeSemester.startDateEpochDay)} – ${BunkMathFormatters.formatEpochDay(activeSemester.endDateEpochDay)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = extColors.muted,
                            )
                            Text(
                                text = "Default target: ${activeSemester.defaultTargetPercent}% · Excused policy: ${BunkMathFormatters.excusedPolicyLabel(activeSemester.excusedPolicy)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = extColors.muted,
                            )
                            OutlinedButton(
                                onClick = onOpenSemesterSwitcher,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, extColors.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp),
                            ) {
                                Text("Switch or Edit Semesters", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }

            item(key = "reminders") {
                StripeCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            BlurCrossfadeIcon(
                                targetState = uiState.remindersEnabled,
                                contentDescription = null,
                                tint = if (uiState.remindersEnabled) MaterialTheme.colorScheme.primary else extColors.muted,
                                iconProvider = { enabled ->
                                    if (enabled) BunkMathIcons.SignalPulse else BunkMathIcons.CancelDay
                                },
                            )
                            Column {
                                Text(
                                    text = "Class-End Reminders",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = uiState.nextAlarmText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extColors.muted,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Enable class-end notifications",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = "Mark Present, Absent, or Cancelled straight from the notification.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extColors.muted,
                                )
                            }
                            SquashSwitch(
                                checked = uiState.remindersEnabled,
                                onCheckedChange = viewModel::setRemindersEnabled,
                            )
                        }

                        if (uiState.requiresNotificationRuntimePermission && !uiState.hasNotificationPermission) {
                            HorizontalDivider(color = extColors.border)
                            Text(
                                text = "Notification permission is off. Grant POST_NOTIFICATIONS so class-end reminders can appear.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 50.dp),
                                ) {
                                    Text("Allow Notifications", style = MaterialTheme.typography.labelMedium)
                                }
                                OutlinedButton(
                                    onClick = { openAppNotificationSettings(context) },
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, extColors.border),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 50.dp),
                                ) {
                                    Text("App Settings", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        } else if (!uiState.areNotificationsAllowed) {
                            HorizontalDivider(color = extColors.border)
                            Text(
                                text = "Notifications are disabled in Android system settings for BunkMath.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            OutlinedButton(
                                onClick = { openAppNotificationSettings(context) },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, extColors.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp),
                            ) {
                                Text("Open Notification Settings", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        HorizontalDivider(color = extColors.border)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = BunkMathIcons.TimetableOutlined,
                                    contentDescription = null,
                                    tint = extColors.muted,
                                )
                                Column {
                                    Text(
                                        text = "Prefer exact class-end timing",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    val subtitle = when {
                                        !uiState.exactAlarmEnabled ->
                                            "Disabled · Using battery-friendly inexact reminders."
                                        !uiState.supportsExactAlarmPermissionSetting ->
                                            "Exact alarms active on this Android version."
                                        uiState.canScheduleExactAlarms ->
                                            "Granted · Fires precisely when each class ends."
                                        else ->
                                            "System permission not granted · Automatically using inexact fallback."
                                    }
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = extColors.muted,
                                    )
                                }
                            }
                            SquashSwitch(
                                checked = uiState.exactAlarmEnabled,
                                onCheckedChange = { enabled ->
                                    viewModel.setExactAlarmEnabled(enabled)
                                    if (enabled &&
                                        uiState.supportsExactAlarmPermissionSetting &&
                                        !uiState.canScheduleExactAlarms
                                    ) {
                                        openExactAlarmSettings(context)
                                    }
                                },
                            )
                        }

                        if (uiState.exactAlarmEnabled &&
                            uiState.supportsExactAlarmPermissionSetting &&
                            !uiState.canScheduleExactAlarms
                        ) {
                            OutlinedButton(
                                onClick = { openExactAlarmSettings(context) },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, extColors.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp),
                            ) {
                                Text("Grant Exact Alarm Permission in Android Settings", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            item(key = "widget") {
                StripeCard(
                    modifier = Modifier.animateContentSize(
                        animationSpec = if (reducedMotion) {
                            tween(120)
                        } else {
                            spring(dampingRatio = 0.8f, stiffness = 380f)
                        },
                    ),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = BunkMathIcons.Widget,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Home Screen Widget",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                            IconButton(onClick = { widgetDetailsExpanded = !widgetDetailsExpanded }) {
                                BlurCrossfadeIcon(
                                    targetState = widgetDetailsExpanded,
                                    contentDescription = if (widgetDetailsExpanded) "Hide widget details" else "Show widget details",
                                    iconSize = 18.dp,
                                    tint = extColors.muted,
                                    iconProvider = { expanded ->
                                        if (expanded) BunkMathIcons.ChevronUp else BunkMathIcons.ChevronDown
                                    },
                                )
                            }
                        }
                        AnimatedVisibility(
                            visible = widgetDetailsExpanded,
                            enter = if (reducedMotion) {
                                fadeIn(tween(120))
                            } else {
                                fadeIn(tween(180, delayMillis = 60)) +
                                    slideInVertically(tween(180, delayMillis = 60)) { 10 }
                            },
                            exit = fadeOut(tween(100)),
                        ) {
                            Text(
                                text = "Add the BunkMath Summary widget to your home screen for overall percentage and today's remaining classes. It refreshes on every change and at midnight.",
                                style = MaterialTheme.typography.bodySmall,
                                color = extColors.muted,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val accepted = runCatching {
                                            GlanceAppWidgetManager(context).requestPinGlanceAppWidget(
                                                receiver = AttendanceWidgetReceiver::class.java,
                                                preview = AttendanceWidget(),
                                            )
                                        }.getOrDefault(false)
                                        widgetStatusNote = if (accepted) {
                                            "Pin prompt sent to your launcher."
                                        } else {
                                            "Launcher pin unavailable — add BunkMath Summary from your home screen widget picker."
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, extColors.border),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 50.dp),
                            ) {
                                Text("Pin Widget", style = MaterialTheme.typography.labelMedium)
                            }
                            PulseConfirmButton(
                                text = "Refresh Now",
                                confirmedText = "Refreshed",
                                state = refreshState,
                                autoResetDelayMs = 1500L,
                                onAutoReset = { refreshState = PulseConfirmState.IDLE },
                                onClick = {
                                    viewModel.refreshWidgetNow()
                                    refreshState = PulseConfirmState.CONFIRMED
                                    widgetStatusNote = "Widget refresh triggered."
                                },
                                containerColor = if (extColors.isDark) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    CosmosPureWhite
                                },
                                contentColor = if (extColors.isDark) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    LightObsidianInk
                                },
                                border = if (extColors.isDark) {
                                    null
                                } else {
                                    BorderStroke(1.dp, LightHeroBorder)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 50.dp),
                            )
                        }
                        widgetStatusNote?.let { note ->
                            Text(
                                text = note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            item(key = "backup") {
                StripeCard(
                    modifier = Modifier.animateContentSize(
                        animationSpec = if (reducedMotion) {
                            tween(120)
                        } else {
                            spring(dampingRatio = 0.8f, stiffness = 380f)
                        },
                    ),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = BunkMathIcons.BackupRestore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Backup & Restore",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                            IconButton(onClick = { backupDetailsExpanded = !backupDetailsExpanded }) {
                                BlurCrossfadeIcon(
                                    targetState = backupDetailsExpanded,
                                    contentDescription = if (backupDetailsExpanded) "Hide backup details" else "Show backup details",
                                    iconSize = 18.dp,
                                    tint = extColors.muted,
                                    iconProvider = { expanded ->
                                        if (expanded) BunkMathIcons.ChevronUp else BunkMathIcons.ChevronDown
                                    },
                                )
                            }
                        }
                        Text(
                            text = "Export a versioned JSON backup of all semesters, subjects, timetable slots, holidays, and attendance records, or restore from an earlier backup file.",
                            style = MaterialTheme.typography.bodySmall,
                            color = extColors.muted,
                        )
                        MorphingProgressButton(
                            label = "Export JSON",
                            isBusy = uiState.isExportBusy,
                            enabled = !uiState.isBackupBusy,
                            icon = BunkMathIcons.BackupRestore,
                            containerColor = if (extColors.isDark) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                CosmosPureWhite
                            },
                            contentColor = if (extColors.isDark) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                LightObsidianInk
                            },
                            border = if (extColors.isDark) {
                                null
                            } else {
                                BorderStroke(1.dp, LightHeroBorder)
                            },
                            onClick = {
                                exportBackupLauncher.launch(viewModel.suggestedBackupFileName())
                            },
                        )
                        OutlinedButton(
                            onClick = {
                                importBackupLauncher.launch(
                                    arrayOf(
                                        "application/json",
                                        "text/plain",
                                        "application/octet-stream",
                                    ),
                                )
                            },
                            enabled = !uiState.isBackupBusy,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, extColors.border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp),
                        ) {
                            Text("Import JSON", style = MaterialTheme.typography.labelMedium)
                        }
                        if (uiState.hasSafetyBackup) {
                            OutlinedButton(
                                onClick = viewModel::requestUndoLastRestore,
                                enabled = !uiState.isBackupBusy,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, extColors.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp),
                            ) {
                                Text("Undo Last Restore", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        if (uiState.isImportBusy) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        uiState.backupStatus?.let { status ->
                            Text(
                                text = status.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (status.isError) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                        }
                        AnimatedVisibility(
                            visible = backupDetailsExpanded,
                            enter = if (reducedMotion) {
                                fadeIn(tween(120))
                            } else {
                                fadeIn(tween(180, delayMillis = 60)) +
                                    slideInVertically(tween(180, delayMillis = 60)) { 10 }
                            },
                            exit = fadeOut(tween(100)),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                HorizontalDivider(color = extColors.border)
                                Text(
                                    text = "Automatic Android Auto Backup is enabled for your attendance database and preferences (excluding WorkManager background jobs).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extColors.muted,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "byok_cloud_repair") {
                StripeCard(
                    modifier = Modifier.animateContentSize(
                        animationSpec = if (reducedMotion) {
                            tween(120)
                        } else {
                            spring(dampingRatio = 0.8f, stiffness = 380f)
                        },
                    ),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Cloud Repair API Key (Optional)",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = if (uiState.hasByokApiKey) {
                                        "Configured · Encrypted on-device, sent direct to Gemini for Repair flagged cells and AI Vision (never included in backups)"
                                    } else {
                                        "Used for Repair flagged cells and full-image Scan with AI Vision"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extColors.muted,
                                )
                            }
                            IconButton(onClick = { byokExpanded = !byokExpanded }) {
                                BlurCrossfadeIcon(
                                    targetState = byokExpanded,
                                    contentDescription = if (byokExpanded) "Collapse API key settings" else "Expand API key settings",
                                    iconSize = 18.dp,
                                    tint = extColors.muted,
                                    iconProvider = { expanded ->
                                        if (expanded) BunkMathIcons.ChevronUp else BunkMathIcons.ChevronDown
                                    },
                                )
                            }
                        }
                        AnimatedVisibility(visible = byokExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "Encrypted with Android Keystore AES/GCM. Used for both Repair flagged cells and full-image Scan with AI Vision — digital PDFs parse 100% offline and never use it. With a key saved, requests go directly from your device to Google's Gemini API (x-goog-api-key header) and are never included in backups. Without a key, PNG images/crops pass through BunkMath's Cloudflare Worker, which may cache non-degraded results for up to 24 hours.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extColors.muted,
                                )
                                OutlinedTextField(
                                    value = byokDraftKey,
                                    onValueChange = { byokDraftKey = it },
                                    label = { Text("Gemini API Key") },
                                    placeholder = { Text("Paste key (e.g. AIza...)") },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = {
                                            viewModel.saveByokApiKey(byokDraftKey)
                                            byokDraftKey = ""
                                        },
                                        enabled = byokDraftKey.isNotBlank(),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp),
                                    ) {
                                        Text("Save Key", style = MaterialTheme.typography.labelMedium)
                                    }
                                    if (uiState.hasByokApiKey) {
                                        OutlinedButton(
                                            onClick = {
                                                viewModel.clearByokApiKey()
                                                byokDraftKey = ""
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                            border = BorderStroke(1.dp, extColors.border),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp),
                                        ) {
                                            Text("Clear Key", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                uiState.byokStatusMessage?.let { msg ->
                                    Text(
                                        text = msg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (BuildConfig.DEBUG) {
                item(key = "debug_tools") {
                    StripeCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = BunkMathIcons.Settings,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Debug Tools",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                            Text(
                                text = "Populate a sample semester with 30 days of records, practicals, holidays, shortfall warnings, and an empty subject to test Analytics and Today.",
                                style = MaterialTheme.typography.bodySmall,
                                color = extColors.muted,
                            )
                            MorphingProgressButton(
                                label = "Seed 30 Days of Sample Data",
                                isBusy = uiState.isSeeding,
                                enabled = !uiState.isSeeding,
                                onClick = viewModel::seed30DaysSampleData,
                            )
                            uiState.debugSeedStatus?.let { status ->
                                Text(
                                    text = status,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }

                item(key = "motion_craft_lab") {
                    StripeCard(
                        modifier = Modifier.clickable(onClick = onOpenShowcase),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = BunkMathIcons.Appearance,
                                    contentDescription = null,
                                    tint = if (extColors.isDark) extColors.cyanHighlight else MaterialTheme.colorScheme.primary,
                                )
                                Column {
                                    Text(
                                        text = "Motion & Craft Lab",
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    Text(
                                        text = "Test physics transitions, motion primitives, and UX craft in isolation",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = extColors.muted,
                                    )
                                }
                            }
                            Icon(
                                imageVector = BunkMathIcons.ChevronRight,
                                contentDescription = "Open Motion & Craft Lab",
                                tint = extColors.muted,
                            )
                        }
                    }
                }
            }

            item(key = "settings_bottom_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    uiState.pendingImport?.let { pending ->
        val summary = pending.summary
        BunkMathAlertDialog(
            onDismissRequest = viewModel::cancelPendingImport,
            title = { Text("Restore Backup?") },
            text = {
                Text(
                    "This will replace all current local data with:\n" +
                        "• ${summary.semesterCount} semesters\n" +
                        "• ${summary.subjectCount} subjects\n" +
                        "• ${summary.baselineCount} baselines\n" +
                        "• ${summary.timetableSlotCount} timetable slots\n" +
                        "• ${summary.attendanceRecordCount} attendance records\n" +
                        "• ${summary.holidayCount} holidays",
                )
            },
            confirmButton = {
                HoldToConfirmButton(
                    text = "Hold to Restore",
                    icon = BunkMathIcons.BackupRestore,
                    onConfirm = viewModel::confirmPendingImport,
                    shape = RoundedCornerShape(8.dp),
                )
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::cancelPendingImport,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    if (uiState.showUndoRestoreDialog) {
        val summary = uiState.safetyBackupSummary
        BunkMathAlertDialog(
            onDismissRequest = viewModel::cancelUndoLastRestore,
            title = { Text("Undo Last Restore?") },
            text = {
                Text(
                    if (summary != null) {
                        "Revert to the safety snapshot saved before your last restore:\n" +
                            "• ${summary.semesterCount} semesters\n" +
                            "• ${summary.subjectCount} subjects\n" +
                            "• ${summary.attendanceRecordCount} attendance records"
                    } else {
                        "Revert all local data to the safety snapshot saved before your last restore?"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = viewModel::confirmUndoLastRestore,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Undo Restore")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::cancelUndoLastRestore,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Cancel")
                }
            },
        )
    }
}

private fun openAppNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val intent = Intent(
        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
        Uri.fromParts("package", context.packageName, null),
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}
