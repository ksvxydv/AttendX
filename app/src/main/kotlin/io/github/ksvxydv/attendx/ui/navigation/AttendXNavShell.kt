package io.github.ksvxydv.attendx.ui.navigation

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import io.github.ksvxydv.attendx.BuildConfig
import io.github.ksvxydv.attendx.R
import io.github.ksvxydv.attendx.ui.analytics.AnalyticsScreen
import io.github.ksvxydv.attendx.ui.analytics.AnalyticsViewModel
import io.github.ksvxydv.attendx.ui.calendar.CalendarScreen
import io.github.ksvxydv.attendx.ui.components.AttendXIcons
import io.github.ksvxydv.attendx.ui.components.CosmicBackdrop
import io.github.ksvxydv.attendx.ui.components.motion.FocusStageBackdropContent
import io.github.ksvxydv.attendx.ui.components.motion.ProvideFocusStage
import io.github.ksvxydv.attendx.ui.components.motion.TransitionShowcaseScreen
import io.github.ksvxydv.attendx.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.attendx.ui.semester.SemesterOnboardingScreen
import io.github.ksvxydv.attendx.ui.semester.SemesterSwitcherSheet
import io.github.ksvxydv.attendx.ui.semester.SemesterViewModel
import io.github.ksvxydv.attendx.ui.settings.SettingsScreen
import io.github.ksvxydv.attendx.ui.settings.SettingsViewModel
import io.github.ksvxydv.attendx.ui.subjects.SubjectEditorScreen
import io.github.ksvxydv.attendx.ui.subjects.SubjectsScreen
import io.github.ksvxydv.attendx.ui.subjects.SubjectsViewModel
import io.github.ksvxydv.attendx.ui.theme.AttendXExtendedColors
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
import io.github.ksvxydv.attendx.ui.theme.LightHeroInk
import io.github.ksvxydv.attendx.ui.theme.LightNavPill
import io.github.ksvxydv.attendx.ui.theme.ObsidianNavPill
import io.github.ksvxydv.attendx.ui.timetable.TimetableScreen
import io.github.ksvxydv.attendx.ui.today.TodayScreen
import io.github.ksvxydv.attendx.ui.today.TodayViewModel
import kotlinx.coroutines.launch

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
        val todayViewModel: TodayViewModel = hiltViewModel()
        val subjectsViewModel: SubjectsViewModel = hiltViewModel()
        val analyticsViewModel: AnalyticsViewModel = hiltViewModel()
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = backStackEntry?.destination
        val currentRoute = currentDestination?.route
        val isSettingsRoute = currentRoute == AttendXRoutes.SETTINGS
        val isShowcaseRoute = currentRoute == AttendXRoutes.SHOWCASE
        val isSubjectEditorRoute = currentRoute?.startsWith("subject_editor") == true
        val isSubScreen = isSettingsRoute || isShowcaseRoute || isSubjectEditorRoute
        val editingSubjectId = backStackEntry?.arguments?.getString("subjectId")
        val extColors = AttendXThemeTokens.colors

        ProvideFocusStage {
            FocusStageBackdropContent(modifier = Modifier.fillMaxSize()) {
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
                                        Box(
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .padding(end = 4.dp)
                                                .clip(CircleShape)
                                                .clickable { showSemesterSwitcher = true },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Surface(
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
                            val selectedTabIndex = TopLevelTab.entries.indexOfFirst { tab ->
                                currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            }
                            AttendXFloatingNavBar(
                                selectedIndex = selectedTabIndex,
                                extColors = extColors,
                                onSelectTab = { tab ->
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                            )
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
                                fadeIn(animationSpec = tween(110)) +
                                    slideInVertically(animationSpec = tween(110)) { it / 48 }
                            },
                            exitTransition = {
                                fadeOut(animationSpec = tween(110))
                            },
                            popEnterTransition = {
                                fadeIn(animationSpec = tween(110))
                            },
                            popExitTransition = {
                                fadeOut(animationSpec = tween(110))
                            },
                            modifier = Modifier
                                .widthIn(max = 840.dp)
                                .fillMaxSize(),
                        ) {
                            composable(AttendXRoutes.TODAY) { TodayScreen(viewModel = todayViewModel) }
                            composable(AttendXRoutes.SUBJECTS) {
                                SubjectsScreen(
                                    viewModel = subjectsViewModel,
                                    onAddSubject = {
                                        navController.navigate(AttendXRoutes.subjectEditorRoute(null))
                                    },
                                    onEditSubject = { subjectId ->
                                        navController.navigate(AttendXRoutes.subjectEditorRoute(subjectId))
                                    },
                                    favoriteSubjectIds = settingsState.favoriteSubjectIds,
                                    onToggleFavorite = settingsViewModel::toggleFavoriteSubject,
                                    onJoinMeeting = { rawUrl ->
                                        val normalized = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
                                            rawUrl
                                        } else {
                                            "https://$rawUrl"
                                        }
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)))
                                        }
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
                            composable(AttendXRoutes.ANALYTICS) { AnalyticsScreen(viewModel = analyticsViewModel) }
                            composable(AttendXRoutes.SETTINGS) {
                                SettingsScreen(
                                    activeSemester = activeSemester,
                                    onOpenSemesterSwitcher = { showSemesterSwitcher = true },
                                    onOpenShowcase = {
                                        if (BuildConfig.DEBUG) {
                                            navController.navigate(AttendXRoutes.SHOWCASE) {
                                                launchSingleTop = true
                                            }
                                        }
                                    },
                                )
                            }
                            if (BuildConfig.DEBUG) {
                                composable(AttendXRoutes.SHOWCASE) {
                                    TransitionShowcaseScreen()
                                }
                            }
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
}

/**
 * Floating bottom navigation bar with a compact icon-only capsule pill that stretches
 * directionally toward the newly selected tab using spring glide physics.
 */
@Composable
internal fun AttendXFloatingNavBar(
    selectedIndex: Int,
    extColors: AttendXExtendedColors,
    onSelectTab: (TopLevelTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = TopLevelTab.entries
    val reducedMotion = rememberReducedMotion()
    val density = LocalDensity.current
    val pillWidthDp = 56.dp
    val pillHeightDp = 32.dp
    val pillWidthPx = with(density) { pillWidthDp.toPx() }
    val pillHeightPx = with(density) { pillHeightDp.toPx() }

    val activeColor = if (extColors.isDark) Color.White else LightHeroInk

    val itemBounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    var pillTopPx by remember { mutableFloatStateOf(0f) }
    val leftEdge = remember { Animatable(0f) }
    val rightEdge = remember { Animatable(0f) }
    val pillAlpha = remember { Animatable(1f) }
    val outgoingLeft = remember { Animatable(0f) }
    val outgoingRight = remember { Animatable(0f) }
    val outgoingAlpha = remember { Animatable(0f) }
    var previousIndex by remember { mutableIntStateOf(selectedIndex) }
    var hasSnappedInitial by remember { mutableStateOf(false) }

    val isValidSelection = selectedIndex in tabs.indices
    val currentBounds = if (isValidSelection) itemBounds[selectedIndex] else null

    LaunchedEffect(selectedIndex, currentBounds, reducedMotion) {
        val target = currentBounds ?: return@LaunchedEffect
        val (targetLeft, targetRight) = target

        if (!hasSnappedInitial) {
            leftEdge.snapTo(targetLeft)
            rightEdge.snapTo(targetRight)
            pillAlpha.snapTo(1f)
            outgoingAlpha.snapTo(0f)
            hasSnappedInitial = true
            previousIndex = selectedIndex
            return@LaunchedEffect
        }

        if (reducedMotion) {
            if (selectedIndex != previousIndex) {
                outgoingLeft.snapTo(leftEdge.value)
                outgoingRight.snapTo(rightEdge.value)
                outgoingAlpha.snapTo(pillAlpha.value)
                leftEdge.snapTo(targetLeft)
                rightEdge.snapTo(targetRight)
                pillAlpha.snapTo(0f)
                previousIndex = selectedIndex
                launch { outgoingAlpha.animateTo(0f, animationSpec = tween(durationMillis = 110)) }
                launch { pillAlpha.animateTo(1f, animationSpec = tween(durationMillis = 110)) }
            } else {
                leftEdge.snapTo(targetLeft)
                rightEdge.snapTo(targetRight)
                pillAlpha.snapTo(1f)
                outgoingAlpha.snapTo(0f)
            }
            return@LaunchedEffect
        }

        outgoingAlpha.snapTo(0f)
        pillAlpha.snapTo(1f)
        val movingRight = selectedIndex >= previousIndex
        previousIndex = selectedIndex

        val leadingSpring = spring<Float>(stiffness = 520f, dampingRatio = 0.72f)
        val trailingSpring = spring<Float>(stiffness = 240f, dampingRatio = 0.78f)
        val leftSpec = if (movingRight) trailingSpring else leadingSpring
        val rightSpec = if (movingRight) leadingSpring else trailingSpring

        launch { leftEdge.animateTo(targetLeft, animationSpec = leftSpec) }
        launch { rightEdge.animateTo(targetRight, animationSpec = rightSpec) }
    }

    Box(
        modifier = modifier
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
            shape = RoundedCornerShape(24.dp),
            color = extColors.navOverlay,
            border = navBorder,
            shadowElevation = if (extColors.isDark) 0.dp else 4.dp,
            tonalElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .selectableGroup()
                    .padding(horizontal = 6.dp, vertical = 6.dp)
                    .drawBehind {
                        val cornerPx = pillHeightPx / 2f
                        drawNavPill(
                            left = outgoingLeft.value,
                            right = outgoingRight.value,
                            top = pillTopPx,
                            height = pillHeightPx,
                            alpha = outgoingAlpha.value,
                            isDark = extColors.isDark,
                            lightPillColor = LightNavPill,
                            cornerRadiusPx = cornerPx,
                        )
                        drawNavPill(
                            left = leftEdge.value,
                            right = rightEdge.value,
                            top = pillTopPx,
                            height = pillHeightPx,
                            alpha = pillAlpha.value,
                            isDark = extColors.isDark,
                            lightPillColor = LightNavPill,
                            cornerRadiusPx = cornerPx,
                        )
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEachIndexed { index, tab ->
                    val selected = index == selectedIndex
                    val label = stringResource(id = tab.labelRes)
                    val itemColor by animateColorAsState(
                        targetValue = if (selected) activeColor else extColors.muted,
                        animationSpec = tween(durationMillis = if (reducedMotion) 90 else 110),
                        label = "nav_tab_color_$index",
                    )
                    val interactionSource = remember { MutableInteractionSource() }
                    var columnTopInRow by remember { mutableFloatStateOf(0f) }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(18.dp))
                            .onGloballyPositioned { coordinates ->
                                val bounds = coordinates.boundsInParent()
                                columnTopInRow = bounds.top
                                val tabCenterX = (bounds.left + bounds.right) / 2f
                                val pair = (tabCenterX - pillWidthPx / 2f) to (tabCenterX + pillWidthPx / 2f)
                                if (itemBounds[index] != pair) {
                                    itemBounds[index] = pair
                                }
                            }
                            .selectable(
                                selected = selected,
                                interactionSource = interactionSource,
                                indication = null,
                                role = Role.Tab,
                                onClick = { onSelectTab(tab) },
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(pillWidthDp)
                                .height(pillHeightDp)
                                .onGloballyPositioned { iconCoords ->
                                    val topInRow = columnTopInRow + iconCoords.boundsInParent().top
                                    if (index == 0 || pillTopPx == 0f) {
                                        pillTopPx = topInRow
                                    }
                                },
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

private fun DrawScope.drawNavPill(
    left: Float,
    right: Float,
    top: Float,
    height: Float,
    alpha: Float,
    isDark: Boolean,
    lightPillColor: Color,
    cornerRadiusPx: Float,
) {
    val width = (right - left).coerceAtLeast(0f)
    if (width <= 0f || height <= 0f || alpha <= 0f) return
    val clampedAlpha = alpha.coerceIn(0f, 1f)
    val radius = CornerRadius(cornerRadiusPx, cornerRadiusPx)

    if (isDark) {
        drawRoundRect(
            color = ObsidianNavPill.copy(alpha = ObsidianNavPill.alpha * clampedAlpha),
            topLeft = Offset(left, top),
            size = Size(width, height),
            cornerRadius = radius,
        )
        val strokePx = 0.75.dp.toPx()
        val halfStroke = strokePx / 2f
        if (width > strokePx && height > strokePx) {
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0x29FFFFFF).copy(alpha = 0.16f * clampedAlpha),
                        Color(0x0DFFFFFF).copy(alpha = 0.05f * clampedAlpha),
                    ),
                ),
                topLeft = Offset(left + halfStroke, top + halfStroke),
                size = Size(width - strokePx, height - strokePx),
                cornerRadius = CornerRadius(
                    (cornerRadiusPx - halfStroke).coerceAtLeast(0f),
                    (cornerRadiusPx - halfStroke).coerceAtLeast(0f),
                ),
                style = Stroke(width = strokePx),
            )
        }
    } else {
        drawRoundRect(
            color = lightPillColor.copy(alpha = lightPillColor.alpha * clampedAlpha),
            topLeft = Offset(left, top),
            size = Size(width, height),
            cornerRadius = radius,
        )
        val strokePx = 0.75.dp.toPx()
        val halfStroke = strokePx / 2f
        if (width > strokePx && height > strokePx) {
            drawRoundRect(
                color = Color(0xFF1E293B).copy(alpha = 0.08f * clampedAlpha),
                topLeft = Offset(left + halfStroke, top + halfStroke),
                size = Size(width - strokePx, height - strokePx),
                cornerRadius = CornerRadius(
                    (cornerRadiusPx - halfStroke).coerceAtLeast(0f),
                    (cornerRadiusPx - halfStroke).coerceAtLeast(0f),
                ),
                style = Stroke(width = strokePx),
            )
        }
    }
}
