package io.github.ksvxydv.bunkmath.ui.navigation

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
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import io.github.ksvxydv.bunkmath.BuildConfig
import io.github.ksvxydv.bunkmath.R
import io.github.ksvxydv.bunkmath.domain.MeetingUrlParser
import io.github.ksvxydv.bunkmath.ui.analytics.AnalyticsScreen
import io.github.ksvxydv.bunkmath.ui.analytics.AnalyticsViewModel
import io.github.ksvxydv.bunkmath.ui.calendar.CalendarScreen
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.CosmicBackdrop
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassStyle
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassTokens
import io.github.ksvxydv.bunkmath.ui.components.obsidianGlass
import io.github.ksvxydv.bunkmath.ui.components.rememberCurrentDarkMix
import io.github.ksvxydv.bunkmath.ui.components.motion.EclipseToggleMath
import io.github.ksvxydv.bunkmath.ui.components.motion.FocusStageBackdropContent
import io.github.ksvxydv.bunkmath.ui.components.motion.ProvideFocusStage
import io.github.ksvxydv.bunkmath.ui.components.motion.TransitionShowcaseScreen
import io.github.ksvxydv.bunkmath.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.bunkmath.ui.semester.SemesterOnboardingScreen
import io.github.ksvxydv.bunkmath.ui.semester.SemesterSwitcherSheet
import io.github.ksvxydv.bunkmath.ui.semester.SemesterViewModel
import io.github.ksvxydv.bunkmath.ui.settings.SettingsScreen
import io.github.ksvxydv.bunkmath.ui.settings.SettingsViewModel
import io.github.ksvxydv.bunkmath.ui.subjects.SubjectEditorScreen
import io.github.ksvxydv.bunkmath.ui.subjects.SubjectsScreen
import io.github.ksvxydv.bunkmath.ui.subjects.SubjectsViewModel
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathExtendedColors
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import io.github.ksvxydv.bunkmath.ui.theme.LightHeroInk
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableImportScreen
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableScreen
import io.github.ksvxydv.bunkmath.ui.today.TodayScreen
import io.github.ksvxydv.bunkmath.ui.today.TodayViewModel
import kotlinx.coroutines.launch

/** Root navigation shell hosting cosmic backdrop, slim header, floating navbar, and all routes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BunkMathNavShell(
    modifier: Modifier = Modifier,
    semesterViewModel: SemesterViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val semesterState by semesterViewModel.uiState.collectAsStateWithLifecycle()
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val navController = rememberNavController()
    var showSemesterSwitcher by rememberSaveable { mutableStateOf(false) }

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
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = backStackEntry?.destination
        val currentRoute = currentDestination?.route
        val isSettingsRoute = currentRoute == BunkMathRoutes.SETTINGS
        val isShowcaseRoute = currentRoute == BunkMathRoutes.SHOWCASE
        val isSubjectEditorRoute = currentRoute?.startsWith("subject_editor") == true
        val isTimetableImportRoute = currentRoute?.startsWith("timetable_import") == true
        val isSubScreen = isSettingsRoute || isShowcaseRoute || isSubjectEditorRoute || isTimetableImportRoute
        var timetableImportExitAction by remember { mutableStateOf<(() -> Unit)?>(null) }
        val editingSubjectId = backStackEntry?.arguments?.getString("subjectId")
        val extColors = BunkMathThemeTokens.colors
        var timetableScanTrigger by rememberSaveable { mutableIntStateOf(0) }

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
                                            stringResource(id = BunkMathRoutes.titleResForRoute(currentRoute))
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
                                        IconButton(
                                            onClick = {
                                                if (isTimetableImportRoute) {
                                                    timetableImportExitAction?.invoke() ?: navController.popBackStack()
                                                } else {
                                                    navController.popBackStack()
                                                }
                                            },
                                        ) {
                                            Icon(
                                                imageVector = BunkMathIcons.Back,
                                                contentDescription = stringResource(id = R.string.action_back),
                                            )
                                        }
                                    }
                                },
                                actions = {
                                    if (!isSubScreen) {
                                        if (currentRoute == BunkMathRoutes.TIMETABLE) {
                                            IconButton(
                                                onClick = { timetableScanTrigger++ },
                                            ) {
                                                Icon(
                                                    imageVector = BunkMathIcons.ScanTimetable,
                                                    contentDescription = stringResource(id = R.string.action_scan_timetable),
                                                )
                                            }
                                        }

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
                                                        imageVector = BunkMathIcons.ChevronDown,
                                                        contentDescription = stringResource(id = R.string.action_switch_semester),
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                }
                                            }
                                        }

                                        IconButton(
                                            onClick = {
                                                navController.navigate(BunkMathRoutes.SETTINGS) {
                                                    launchSingleTop = true
                                                }
                                            },
                                        ) {
                                            Icon(
                                                imageVector = BunkMathIcons.Settings,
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
                            BunkMathFloatingNavBar(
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
                            startDestination = BunkMathRoutes.TODAY,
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
                            composable(BunkMathRoutes.TODAY) { TodayScreen(viewModel = todayViewModel) }
                            composable(BunkMathRoutes.SUBJECTS) {
                                SubjectsScreen(
                                    viewModel = subjectsViewModel,
                                    onAddSubject = {
                                        navController.navigate(BunkMathRoutes.subjectEditorRoute(null))
                                    },
                                    onEditSubject = { subjectId ->
                                        navController.navigate(BunkMathRoutes.subjectEditorRoute(subjectId))
                                    },
                                    favoriteSubjectIds = settingsState.favoriteSubjectIds,
                                    onToggleFavorite = settingsViewModel::toggleFavoriteSubject,
                                    onJoinMeeting = { rawUrl ->
                                        MeetingUrlParser.parse(rawUrl)?.let { safeUrl ->
                                            runCatching {
                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)))
                                            }
                                        }
                                    },
                                )
                            }
                            composable(
                                route = BunkMathRoutes.SUBJECT_EDITOR,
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
                            composable(BunkMathRoutes.TIMETABLE) {
                                TimetableScreen(
                                    defaultLabUnits = settingsState.defaultLabUnits,
                                    externalScanTrigger = timetableScanTrigger,
                                    onScanSessionCreated = { sessionId ->
                                        navController.navigate(
                                            BunkMathRoutes.timetableImportRoute(sessionId),
                                        ) {
                                            launchSingleTop = true
                                        }
                                    },
                                )
                            }
                            composable(
                                route = BunkMathRoutes.TIMETABLE_IMPORT,
                                arguments = listOf(
                                    navArgument(BunkMathRoutes.ARG_SESSION_ID) {
                                        type = NavType.StringType
                                        nullable = true
                                        defaultValue = null
                                    },
                                ),
                            ) {
                                TimetableImportScreen(
                                    onNavigateBack = { navController.popBackStack() },
                                    onRegisterExitAction = { exitAction -> timetableImportExitAction = exitAction },
                                )
                            }
                            composable(BunkMathRoutes.CALENDAR) { CalendarScreen() }
                            composable(BunkMathRoutes.ANALYTICS) { AnalyticsScreen(viewModel = analyticsViewModel) }
                            composable(BunkMathRoutes.SETTINGS) {
                                SettingsScreen(
                                    activeSemester = activeSemester,
                                    onOpenSemesterSwitcher = { showSemesterSwitcher = true },
                                    onOpenShowcase = {
                                        if (BuildConfig.DEBUG) {
                                            navController.navigate(BunkMathRoutes.SHOWCASE) {
                                                launchSingleTop = true
                                            }
                                        }
                                    },
                                    viewModel = settingsViewModel,
                                )
                            }
                            if (BuildConfig.DEBUG) {
                                composable(BunkMathRoutes.SHOWCASE) {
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
internal fun BunkMathFloatingNavBar(
    selectedIndex: Int,
    extColors: BunkMathExtendedColors,
    onSelectTab: (TopLevelTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = TopLevelTab.entries
    val reducedMotion = rememberReducedMotion()
    val density = LocalDensity.current
    val darkMix = rememberCurrentDarkMix()
    val pillWidthDp = 56.dp
    val pillHeightDp = 32.dp
    val pillWidthPx = with(density) { pillWidthDp.toPx() }
    val pillHeightPx = with(density) { pillHeightDp.toPx() }
    val rimWidthPx = with(density) { 0.85.dp.toPx() }
    val shadowKeyOffsetYPx = with(density) { 1.dp.toPx() }
    val shadowAmbientOffsetYPx = with(density) { 2.4.dp.toPx() }

    val activeColor = lerp(LightHeroInk, Color.White, EclipseToggleMath.foregroundMix(darkMix))
    val controlPillStyle = remember(darkMix) {
        ObsidianGlassTokens.resolve(
            level = ObsidianGlassLevel.Control,
            darkMix = darkMix,
        )
    }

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
        val navShape = CircleShape
        val pillTopForBrush = pillTopPx
        val pillFillBrush = remember(controlPillStyle, pillTopForBrush, pillHeightPx) {
            Brush.verticalGradient(
                colors = listOf(controlPillStyle.fillTop, controlPillStyle.fillMid, controlPillStyle.fillBottom),
                startY = pillTopForBrush,
                endY = (pillTopForBrush + pillHeightPx).coerceAtLeast(pillTopForBrush + 1f),
            )
        }
        val pillSheenBrush = remember(controlPillStyle, pillTopForBrush, pillHeightPx) {
            Brush.verticalGradient(
                colors = listOf(controlPillStyle.sheenColor, Color.Transparent),
                startY = pillTopForBrush,
                endY = (pillTopForBrush + pillHeightPx * 0.58f).coerceAtLeast(pillTopForBrush + 1f),
            )
        }
        val pillBottomGlowBrush = remember(controlPillStyle, pillTopForBrush, pillHeightPx) {
            val startY = pillTopForBrush + pillHeightPx * 0.72f
            Brush.verticalGradient(
                colors = listOf(Color.Transparent, controlPillStyle.bottomGlowColor),
                startY = startY,
                endY = (pillTopForBrush + pillHeightPx).coerceAtLeast(startY + 1f),
            )
        }
        val pillRimBrush = remember(controlPillStyle, pillTopForBrush, pillHeightPx) {
            Brush.verticalGradient(
                colors = listOf(controlPillStyle.rimTopLeft, controlPillStyle.rimMid, controlPillStyle.rimBottomRight),
                startY = pillTopForBrush,
                endY = (pillTopForBrush + pillHeightPx).coerceAtLeast(pillTopForBrush + 1f),
            )
        }

        Surface(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .obsidianGlass(
                    shape = navShape,
                    level = ObsidianGlassLevel.FloatingChrome,
                    darkMix = darkMix,
                ),
            shape = navShape,
            color = Color.Transparent,
            shadowElevation = 0.dp,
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
                            style = controlPillStyle,
                            fillBrush = pillFillBrush,
                            sheenBrush = pillSheenBrush,
                            bottomGlowBrush = pillBottomGlowBrush,
                            rimBrush = pillRimBrush,
                            rimWidthPx = rimWidthPx,
                            shadowKeyOffsetYPx = shadowKeyOffsetYPx,
                            shadowAmbientOffsetYPx = shadowAmbientOffsetYPx,
                            cornerRadiusPx = cornerPx,
                        )
                        drawNavPill(
                            left = leftEdge.value,
                            right = rightEdge.value,
                            top = pillTopPx,
                            height = pillHeightPx,
                            alpha = pillAlpha.value,
                            style = controlPillStyle,
                            fillBrush = pillFillBrush,
                            sheenBrush = pillSheenBrush,
                            bottomGlowBrush = pillBottomGlowBrush,
                            rimBrush = pillRimBrush,
                            rimWidthPx = rimWidthPx,
                            shadowKeyOffsetYPx = shadowKeyOffsetYPx,
                            shadowAmbientOffsetYPx = shadowAmbientOffsetYPx,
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
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                lineHeight = 13.sp,
                                letterSpacing = 0.sp,
                            ),
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                            color = itemColor,
                            softWrap = false,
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
    style: ObsidianGlassStyle,
    fillBrush: Brush,
    sheenBrush: Brush,
    bottomGlowBrush: Brush,
    rimBrush: Brush,
    rimWidthPx: Float,
    shadowKeyOffsetYPx: Float,
    shadowAmbientOffsetYPx: Float,
    cornerRadiusPx: Float,
) {
    val width = (right - left).coerceAtLeast(0f)
    if (width <= 0f || height <= 0f || alpha <= 0f) return
    val clampedAlpha = alpha.coerceIn(0f, 1f)
    val radius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
    val topLeft = Offset(left, top)
    val pillSize = Size(width, height)

    // Soft grounded shadow matching ObsidianGlassLevel.Control
    if (style.shadowAmbientAlpha > 0.001f) {
        drawRoundRect(
            color = Color.Black.copy(alpha = style.shadowAmbientAlpha * clampedAlpha),
            topLeft = Offset(left, top + shadowAmbientOffsetYPx),
            size = pillSize,
            cornerRadius = radius,
        )
    }
    if (style.shadowKeyAlpha > 0.001f) {
        drawRoundRect(
            color = Color.Black.copy(alpha = style.shadowKeyAlpha * clampedAlpha),
            topLeft = Offset(left, top + shadowKeyOffsetYPx),
            size = pillSize,
            cornerRadius = radius,
        )
    }

    // Raised liquid-glass pill fill
    drawRoundRect(
        brush = fillBrush,
        topLeft = topLeft,
        size = pillSize,
        cornerRadius = radius,
        alpha = clampedAlpha,
    )

    // Internal top sheen and subtle lower bounce highlight (brushes fade to Transparent to match capsule corners)
    drawRoundRect(
        brush = sheenBrush,
        topLeft = topLeft,
        size = pillSize,
        cornerRadius = radius,
        alpha = clampedAlpha,
    )
    drawRoundRect(
        brush = bottomGlowBrush,
        topLeft = topLeft,
        size = pillSize,
        cornerRadius = radius,
        alpha = clampedAlpha,
    )

    // Specular rim stroke
    val halfStroke = rimWidthPx / 2f
    if (width > rimWidthPx && height > rimWidthPx) {
        drawRoundRect(
            brush = rimBrush,
            topLeft = Offset(left + halfStroke, top + halfStroke),
            size = Size(width - rimWidthPx, height - rimWidthPx),
            cornerRadius = CornerRadius(
                (cornerRadiusPx - halfStroke).coerceAtLeast(0f),
                (cornerRadiusPx - halfStroke).coerceAtLeast(0f),
            ),
            alpha = clampedAlpha,
            style = Stroke(width = rimWidthPx),
        )
    }
}
