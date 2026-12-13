package io.github.ksvxydv.attendx.ui.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.ksvxydv.attendx.R
import io.github.ksvxydv.attendx.ui.analytics.AnalyticsScreen
import io.github.ksvxydv.attendx.ui.calendar.CalendarScreen
import io.github.ksvxydv.attendx.ui.settings.SettingsScreen
import io.github.ksvxydv.attendx.ui.subjects.SubjectsScreen
import io.github.ksvxydv.attendx.ui.timetable.TimetableScreen
import io.github.ksvxydv.attendx.ui.today.TodayScreen

/** Root navigation shell hosting the 5 primary tabs and the Settings action. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendXNavShell(modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val currentRoute = currentDestination?.route
    val isSettingsRoute = currentRoute == AttendXRoutes.SETTINGS

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(text = stringResource(id = AttendXRoutes.titleResForRoute(currentRoute)))
                },
                navigationIcon = {
                    if (isSettingsRoute) {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(id = R.string.action_back),
                            )
                        }
                    }
                },
                actions = {
                    if (!isSettingsRoute) {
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
            if (!isSettingsRoute) {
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
            composable(AttendXRoutes.SUBJECTS) { SubjectsScreen() }
            composable(AttendXRoutes.TIMETABLE) { TimetableScreen() }
            composable(AttendXRoutes.CALENDAR) { CalendarScreen() }
            composable(AttendXRoutes.ANALYTICS) { AnalyticsScreen() }
            composable(AttendXRoutes.SETTINGS) { SettingsScreen() }
        }
    }
}
