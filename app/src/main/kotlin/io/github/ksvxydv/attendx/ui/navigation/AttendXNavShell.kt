package io.github.ksvxydv.attendx.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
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
import io.github.ksvxydv.attendx.ui.components.AttendXIcons
import io.github.ksvxydv.attendx.ui.components.CosmicBackdrop
import io.github.ksvxydv.attendx.ui.semester.SemesterOnboardingScreen
import io.github.ksvxydv.attendx.ui.semester.SemesterSwitcherSheet
import io.github.ksvxydv.attendx.ui.semester.SemesterViewModel
import io.github.ksvxydv.attendx.ui.settings.SettingsScreen
import io.github.ksvxydv.attendx.ui.settings.SettingsViewModel
import io.github.ksvxydv.attendx.ui.subjects.SubjectEditorScreen
import io.github.ksvxydv.attendx.ui.subjects.SubjectsScreen
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
import io.github.ksvxydv.attendx.ui.theme.ObsidianNavPill
import io.github.ksvxydv.attendx.ui.timetable.TimetableScreen
import io.github.ksvxydv.attendx.ui.today.TodayScreen

/** Root navigation shell hosting cosmic backdrop, slim header, floating navbar, and all routes. */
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

    CosmicBackdrop(modifier = modifier) {
        when {
            semesterState.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                return@CosmicBackdrop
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
                )
                return@CosmicBackdrop
            }
        }

        val activeSemester = semesterState.activeSemester ?: return@CosmicBackdrop
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = backStackEntry?.destination
        val currentRoute = currentDestination?.route
        val isSettingsRoute = currentRoute == AttendXRoutes.SETTINGS
        val isSubjectEditorRoute = currentRoute?.startsWith("subject_editor") == true
        val isSubScreen = isSettingsRoute || isSubjectEditorRoute
        val editingSubjectId = backStackEntry?.arguments?.getString("subjectId")
        val extColors = AttendXThemeTokens.colors

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            topBar = {
                Column {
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
                                style = MaterialTheme.typography.headlineLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        navigationIcon = {
                            if (isSubScreen) {
                                IconButton(onClick = { navController.popBackStack() }) {
                                    Icon(
                                        imageVector = AttendXIcons.Back,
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
                                        .clip(CircleShape)
                                        .clickable { showSemesterSwitcher = true },
                                    shape = CircleShape,
                                    color = extColors.subtleSurface,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    border = BorderStroke(1.dp, extColors.border),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = activeSemester.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Icon(
                                            imageVector = AttendXIcons.ChevronDown,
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
                                        imageVector = AttendXIcons.Settings,
                                        contentDescription = stringResource(id = R.string.nav_settings),
                                    )
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            titleContentColor = MaterialTheme.colorScheme.onSurface,
                            actionIconContentColor = MaterialTheme.colorScheme.onSurface,
                            navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    )
                    HorizontalDivider(color = extColors.border)
                }
            },
            bottomBar = {
                if (!isSubScreen) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val navBorder = if (extColors.isDark) {
                            BorderStroke(
                                width = 1.dp,
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.16f),
                                        Color.White.copy(alpha = 0.08f),
                                    ),
                                ),
                            )
                        } else {
                            BorderStroke(1.dp, extColors.border)
                        }
                        Surface(
                            modifier = Modifier
                                .widthIn(max = 680.dp)
                                .fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = extColors.navOverlay,
                            border = navBorder,
                            shadowElevation = 0.dp,
                            tonalElevation = 0.dp,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(68.dp)
                                    .selectableGroup()
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TopLevelTab.entries.forEach { tab ->
                                    val selected = currentDestination
                                        ?.hierarchy
                                        ?.any { it.route == tab.route } == true
                                    val label = stringResource(id = tab.labelRes)
                                    val activeColor = if (extColors.isDark) {
                                        Color.White
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                    val itemColor = if (selected) activeColor else extColors.muted
                                    val interactionSource = remember { MutableInteractionSource() }

                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(10.dp))
                                            .selectable(
                                                selected = selected,
                                                interactionSource = interactionSource,
                                                indication = null,
                                                role = Role.Tab,
                                                onClick = {
                                                    navController.navigate(tab.route) {
                                                        popUpTo(navController.graph.findStartDestination().id) {
                                                            saveState = true
                                                        }
                                                        launchSingleTop = true
                                                        restoreState = true
                                                    }
                                                },
                                            ),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        val pillModifier = if (selected) {
                                            if (extColors.isDark) {
                                                Modifier
                                                    .background(ObsidianNavPill, RoundedCornerShape(15.dp))
                                                    .border(
                                                        width = 0.75.dp,
                                                        brush = Brush.verticalGradient(
                                                            colors = listOf(
                                                                Color.White.copy(alpha = 0.22f),
                                                                Color.White.copy(alpha = 0.03f),
                                                            ),
                                                        ),
                                                        shape = RoundedCornerShape(15.dp),
                                                    )
                                            } else {
                                                Modifier.background(
                                                    MaterialTheme.colorScheme.primaryContainer,
                                                    RoundedCornerShape(15.dp),
                                                )
                                            }
                                        } else {
                                            Modifier
                                        }

                                        Box(
                                            modifier = Modifier
                                                .width(54.dp)
                                                .height(30.dp)
                                                .then(pillModifier),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = label,
                                                tint = itemColor,
                                                modifier = Modifier.size(21.dp),
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                            color = itemColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter,
            ) {
                NavHost(
                    navController = navController,
                    startDestination = AttendXRoutes.TODAY,
                    enterTransition = {
                        fadeIn(animationSpec = tween(220)) +
                            slideInVertically(animationSpec = tween(220)) { it / 28 }
                    },
                    exitTransition = {
                        fadeOut(animationSpec = tween(160))
                    },
                    popEnterTransition = {
                        fadeIn(animationSpec = tween(220))
                    },
                    popExitTransition = {
                        fadeOut(animationSpec = tween(160))
                    },
                    modifier = Modifier
                        .widthIn(max = 840.dp)
                        .fillMaxSize(),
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
}
