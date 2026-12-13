package io.github.ksvxydv.attendx.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.ksvxydv.attendx.R
import io.github.ksvxydv.attendx.ui.analytics.AnalyticsScreen
import io.github.ksvxydv.attendx.ui.calendar.CalendarScreen
import io.github.ksvxydv.attendx.ui.semester.SemesterOnboardingScreen
import io.github.ksvxydv.attendx.ui.semester.SemesterSwitcherSheet
import io.github.ksvxydv.attendx.ui.semester.SemesterViewModel
import io.github.ksvxydv.attendx.ui.settings.SettingsScreen
import io.github.ksvxydv.attendx.ui.settings.SettingsViewModel
import io.github.ksvxydv.attendx.ui.subjects.SubjectEditorScreen
import io.github.ksvxydv.attendx.ui.subjects.SubjectsScreen
import io.github.ksvxydv.attendx.ui.timetable.TimetableScreen
import io.github.ksvxydv.attendx.ui.today.TodayScreen

/** Root navigation shell hosting semester onboarding, the 5 primary tabs, Subject Editor, and Settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendXNavShell(
    modifier: Modifier = Modifier,
    semesterViewModel: SemesterViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val semesterState by semesterViewModel.uiState.collectAsStateWithLifecycle()
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showSemesterSwitcher by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        settingsViewModel.markNotificationPromptShown()
        settingsViewModel.refreshSystemStatus(reschedule = true)
    }

    LaunchedEffect(
        semesterState.activeSemester?.id,
        settingsState.isLoaded,
        settingsState.notificationPromptShown,
    ) {
        if (semesterState.activeSemester != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            settingsState.isLoaded &&
            !settingsState.notificationPromptShown
        ) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            settingsViewModel.markNotificationPromptShown()
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    when {
        semesterState.isLoading -> {
            Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }

        semesterState.activeSemester == null -> {
            SemesterOnboardingScreen(
                uiState = semesterState,
                onCreateSemester = { name, start, end, target, policy ->
                    semesterViewModel.saveSemester(
                        existingId = null,
                        name = name,
                        startDateEpochDay = start,
                        endDateEpochDay = end,
                        defaultTargetPercent = target,
                        excusedPolicy = policy,
                        makeActive = true,
                    )
                },
                onSelectExisting = semesterViewModel::switchActiveSemester,
                modifier = modifier,
            )
            return
        }
    }

    val activeSemester = semesterState.activeSemester ?: return
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val currentRoute = currentDestination?.route
    val isSettingsRoute = currentRoute == AttendXRoutes.SETTINGS
    val isSubjectEditorRoute = currentRoute?.startsWith("subject_editor") == true
    val isSubScreen = isSettingsRoute || isSubjectEditorRoute
    val editingSubjectId = backStackEntry?.arguments?.getString("subjectId")

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    val titleText = when {
                        isSubjectEditorRoute && !editingSubjectId.isNullOrBlank() ->
                            stringResource(id = R.string.nav_edit_subject)
                        isSubjectEditorRoute ->
                            stringResource(id = R.string.nav_add_subject)
                        else ->
                            stringResource(id = AttendXRoutes.titleResForRoute(currentRoute))
                    }
                    Text(
                        text = titleText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (isSubScreen) {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(id = R.string.action_back),
                            )
                        }
                    }
                },
                actions = {
                    if (!isSubScreen) {
                        Surface(
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { showSemesterSwitcher = true },
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = activeSemester.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Icon(
                                    imageVector = Icons.Outlined.KeyboardArrowDown,
                                    contentDescription = stringResource(id = R.string.action_switch_semester),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                navController.navigate(AttendXRoutes.SETTINGS) {
                                    launchSingleTop = true
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = stringResource(id = R.string.nav_settings),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
        bottomBar = {
            if (!isSubScreen) {
                NavigationBar {
                    TopLevelTab.entries.forEach { tab ->
                        val selected = currentDestination
                            ?.hierarchy
                            ?.any { it.route == tab.route } == true
                        val label = stringResource(id = tab.labelRes)
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = label,
                                )
                            },
                            label = { Text(text = label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AttendXRoutes.TODAY,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            composable(AttendXRoutes.TODAY) { TodayScreen() }
            composable(AttendXRoutes.SUBJECTS) {
                SubjectsScreen(
                    onAddSubject = {
                        navController.navigate(AttendXRoutes.subjectEditorRoute(null))
                    },
                    onEditSubject = { subjectId ->
                        navController.navigate(AttendXRoutes.subjectEditorRoute(subjectId))
                    },
                )
            }
            composable(
                route = AttendXRoutes.SUBJECT_EDITOR,
                arguments = listOf(
                    navArgument("subjectId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) {
                SubjectEditorScreen(
                    onNavigateBack = { navController.popBackStack() },
                )
            }
            composable(AttendXRoutes.TIMETABLE) { TimetableScreen() }
            composable(AttendXRoutes.CALENDAR) { CalendarScreen() }
            composable(AttendXRoutes.ANALYTICS) { AnalyticsScreen() }
            composable(AttendXRoutes.SETTINGS) {
                SettingsScreen(
                    activeSemester = activeSemester,
                    onOpenSemesterSwitcher = { showSemesterSwitcher = true },
                )
            }
        }
    }

    if (showSemesterSwitcher) {
        SemesterSwitcherSheet(
            uiState = semesterState,
            onDismiss = { showSemesterSwitcher = false },
            onSwitchSemester = semesterViewModel::switchActiveSemester,
            onSaveSemester = { existingId, name, start, end, target, policy, makeActive ->
                semesterViewModel.saveSemester(
                    existingId = existingId,
                    name = name,
                    startDateEpochDay = start,
                    endDateEpochDay = end,
                    defaultTargetPercent = target,
                    excusedPolicy = policy,
                    makeActive = makeActive,
                )
            },
        )
    }
}
