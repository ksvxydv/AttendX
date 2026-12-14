package io.github.ksvxydv.attendx.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import io.github.ksvxydv.attendx.ui.components.AttendXIcons
import io.github.ksvxydv.attendx.ui.components.StripeCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import io.github.ksvxydv.attendx.ui.components.StripeCard
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
import kotlinx.coroutines.launch

/** Settings screen hosting theme selector, semester switching, reminders, widget controls, and backups. */
@Composable
fun SettingsScreen(
    activeSemester: Semester? = null,
    onOpenSemesterSwitcher: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var widgetStatusNote by remember { mutableStateOf<String?>(null) }
    val extColors = AttendXThemeTokens.colors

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

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Appearance / Theme Mode Selector
        StripeCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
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
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ThemeMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = uiState.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = ThemeMode.entries.size,
                                baseShape = RoundedCornerShape(8.dp),
                            ),
                            label = {
                                Text(
                                    text = when (mode) {
                                        ThemeMode.SYSTEM -> "System"
                                        ThemeMode.LIGHT -> "Light"
                                        ThemeMode.DARK -> "Dark"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                        )
                    }
                }
            }
        }

        if (activeSemester != null) {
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

        StripeCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = AttendXIcons.SignalPulse,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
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
                    Switch(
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
                    Switch(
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

        StripeCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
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
                Text(
                    text = "Add the AttendX Summary widget to your home screen for overall percentage and today's remaining classes. It refreshes on every change and at midnight.",
                    style = MaterialTheme.typography.bodySmall,
                    color = extColors.muted,
                )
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
                    OutlinedButton(
                        onClick = {
                            viewModel.refreshWidgetNow()
                            widgetStatusNote = "Widget refresh triggered."
                        },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, extColors.border),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp),
                    ) {
                        Text("Refresh Now", style = MaterialTheme.typography.labelMedium)
                    }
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

        StripeCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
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
                Text(
                    text = "Export a versioned JSON backup of all semesters, subjects, timetable slots, holidays, and attendance records, or restore from an earlier backup file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = extColors.muted,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            exportBackupLauncher.launch(viewModel.suggestedBackupFileName())
                        },
                        enabled = !uiState.isBackupBusy,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp),
                    ) {
                        Text("Export JSON", style = MaterialTheme.typography.labelMedium)
                    }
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
                            .weight(1f)
                            .heightIn(min = 50.dp),
                    ) {
                        Text("Import JSON", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (uiState.isBackupBusy) {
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
                HorizontalDivider(color = extColors.border)
                Text(
                    text = "Automatic Android Auto Backup is enabled for your attendance database and preferences (excluding WorkManager background jobs).",
                    style = MaterialTheme.typography.bodySmall,
                    color = extColors.muted,
                )
            }
        }

        if (BuildConfig.DEBUG) {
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
                    Button(
                        onClick = viewModel::seed30DaysSampleData,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp),
                    ) {
                        Text("Seed 30 Days of Sample Data", style = MaterialTheme.typography.labelLarge)
                    }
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
    }

    uiState.pendingImport?.let { pending ->
        val summary = pending.summary
        AlertDialog(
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
                Button(
                    onClick = viewModel::confirmPendingImport,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text("Replace & Restore")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelPendingImport) {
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
