package io.github.ksvxydv.attendx.ui.settings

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
import io.github.ksvxydv.attendx.ui.components.AttendXAlertDialog
import io.github.ksvxydv.attendx.ui.components.AttendXIcons
import io.github.ksvxydv.attendx.ui.components.StripeCard
import io.github.ksvxydv.attendx.ui.components.motion.BlurCrossfadeIcon
import io.github.ksvxydv.attendx.ui.components.motion.GlidingSegmentedControl
import io.github.ksvxydv.attendx.ui.components.motion.HoldToConfirmButton
import io.github.ksvxydv.attendx.ui.components.motion.MorphingProgressButton
import io.github.ksvxydv.attendx.ui.components.motion.PulseConfirmButton
import io.github.ksvxydv.attendx.ui.components.motion.PulseConfirmState
import io.github.ksvxydv.attendx.ui.components.motion.SquashSwitch
import io.github.ksvxydv.attendx.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.attendx.ui.components.motion.rubberBandOverscroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ksvxydv.attendx.BuildConfig
import io.github.ksvxydv.attendx.data.preferences.ThemeMode
import io.github.ksvxydv.attendx.domain.model.Semester
import io.github.ksvxydv.attendx.platform.widget.AttendanceWidget
import io.github.ksvxydv.attendx.platform.widget.AttendanceWidgetReceiver
import io.github.ksvxydv.attendx.ui.components.AttendXFormatters
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
import io.github.ksvxydv.attendx.ui.theme.CosmosPureWhite
import io.github.ksvxydv.attendx.ui.theme.LightHeroBorder
import io.github.ksvxydv.attendx.ui.theme.LightObsidianInk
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
    var backupDetailsExpanded by remember { mutableStateOf(false) }
    var widgetDetailsExpanded by remember { mutableStateOf(false) }
    val extColors = AttendXThemeTokens.colors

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
                            BlurCrossfadeIcon(
                                targetState = uiState.themeMode,
                                contentDescription = null,
                                tint = if (extColors.isDark) extColors.cyanHighlight else MaterialTheme.colorScheme.primary,
                                iconProvider = { mode ->
                                    when (mode) {
                                        ThemeMode.SYSTEM -> AttendXIcons.Appearance
                                        ThemeMode.LIGHT -> AttendXIcons.Holiday
                                        ThemeMode.DARK -> AttendXIcons.TodaySelected
                                    }
                                },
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
                        GlidingSegmentedControl(
                            options = ThemeMode.entries,
                            selectedIndex = ThemeMode.entries.indexOf(uiState.themeMode),
                            onSelect = { _, mode -> viewModel.setThemeMode(mode) },
                            labelProvider = { mode ->
                                when (mode) {
                                    ThemeMode.SYSTEM -> "System"
                                    ThemeMode.LIGHT -> "Light"
                                    ThemeMode.DARK -> "Dark"
                                }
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
                                    imageVector = AttendXIcons.SubjectsOutlined,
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
                                text = "${AttendXFormatters.formatEpochDay(activeSemester.startDateEpochDay)} – ${AttendXFormatters.formatEpochDay(activeSemester.endDateEpochDay)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = extColors.muted,
                            )
                            Text(
                                text = "Default target: ${activeSemester.defaultTargetPercent}% · Excused policy: ${AttendXFormatters.excusedPolicyLabel(activeSemester.excusedPolicy)}",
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
                                    if (enabled) AttendXIcons.SignalPulse else AttendXIcons.CancelDay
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
                                text = "Notifications are disabled in Android system settings for AttendX.",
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
                                    imageVector = AttendXIcons.TimetableOutlined,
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
                                    imageVector = AttendXIcons.Widget,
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
                                        if (expanded) AttendXIcons.ChevronUp else AttendXIcons.ChevronDown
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
                                text = "Add the AttendX Summary widget to your home screen for overall percentage and today's remaining classes. It refreshes on every change and at midnight.",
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
                                            "Launcher pin unavailable — add AttendX Summary from your home screen widget picker."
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
                                    imageVector = AttendXIcons.BackupRestore,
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
                                        if (expanded) AttendXIcons.ChevronUp else AttendXIcons.ChevronDown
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
                            icon = AttendXIcons.BackupRestore,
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

            if (BuildConfig.DEBUG) {
                item(key = "debug_tools") {
                    StripeCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = AttendXIcons.Settings,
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
                                    imageVector = AttendXIcons.Appearance,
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
                                imageVector = AttendXIcons.ChevronRight,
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
        AttendXAlertDialog(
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
                    icon = AttendXIcons.BackupRestore,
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
