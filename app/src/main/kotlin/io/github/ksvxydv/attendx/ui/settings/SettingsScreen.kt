package io.github.ksvxydv.attendx.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ksvxydv.attendx.BuildConfig
import io.github.ksvxydv.attendx.domain.model.Semester
import io.github.ksvxydv.attendx.platform.widget.AttendanceWidget
import io.github.ksvxydv.attendx.platform.widget.AttendanceWidgetReceiver
import io.github.ksvxydv.attendx.ui.components.AttendXFormatters
import kotlinx.coroutines.launch

/** Settings screen hosting semester switching, notification permissions, exact-alarm toggles, and widget controls. */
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
        if (activeSemester != null) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.School,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column {
                            Text(
                                text = "Active Semester",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = activeSemester.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Text(
                        text = "${AttendXFormatters.formatEpochDay(activeSemester.startDateEpochDay)} – ${AttendXFormatters.formatEpochDay(activeSemester.endDateEpochDay)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Default target: ${activeSemester.defaultTargetPercent}% · Excused policy: ${AttendXFormatters.excusedPolicyLabel(activeSemester.excusedPolicy)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onOpenSemesterSwitcher,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Switch or Edit Semesters")
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text(
                            text = "Class-End Reminders",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = uiState.nextAlarmText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Mark Present, Absent, or Cancelled straight from the notification.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = uiState.remindersEnabled,
                        onCheckedChange = viewModel::setRemindersEnabled,
                    )
                }

                if (uiState.requiresNotificationRuntimePermission && !uiState.hasNotificationPermission) {
                    HorizontalDivider()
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
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Allow Notifications")
                        }
                        OutlinedButton(
                            onClick = { openAppNotificationSettings(context) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("App Settings")
                        }
                    }
                } else if (!uiState.areNotificationsAllowed) {
                    HorizontalDivider()
                    Text(
                        text = "Notifications are disabled in Android system settings for AttendX.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    OutlinedButton(
                        onClick = { openAppNotificationSettings(context) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Open Notification Settings")
                    }
                }

                HorizontalDivider()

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
                            imageVector = Icons.Outlined.Alarm,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column {
                            Text(
                                text = "Prefer exact class-end timing",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Grant Exact Alarm Permission in Android Settings")
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Widgets,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Home Screen Widget",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = "Add the AttendX Summary widget to your home screen for overall percentage and today's remaining classes. It refreshes on every change and at midnight.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Pin Widget")
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.refreshWidgetNow()
                            widgetStatusNote = "Widget refresh triggered."
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Refresh Now")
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

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Backup,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Backup & Restore",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = "Export a versioned JSON backup of all semesters, subjects, timetable slots, holidays, and attendance records, or restore from an earlier backup file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Export JSON")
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
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Import JSON")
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
                HorizontalDivider()
                Text(
                    text = "Automatic Android Auto Backup is enabled for your attendance database and preferences (excluding WorkManager background jobs).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (BuildConfig.DEBUG) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.BugReport,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                        )
                        Text(
                            text = "Debug Tools",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        text = "Populate a sample semester with 30 days of records, weighted labs, holidays, shortfall warnings, and an empty subject to test Analytics and Today.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = viewModel::seed30DaysSampleData,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Seed 30 Days of Sample Data")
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
                Button(onClick = viewModel::confirmPendingImport) {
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
