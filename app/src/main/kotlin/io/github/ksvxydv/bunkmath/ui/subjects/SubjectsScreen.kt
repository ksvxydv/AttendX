package io.github.ksvxydv.bunkmath.ui.subjects

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ksvxydv.bunkmath.domain.MeetingUrlParser
import io.github.ksvxydv.bunkmath.ui.components.AttendanceEligibilityBar
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFloatingActionButton
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.ComponentShortBadge
import io.github.ksvxydv.bunkmath.ui.components.StandingBadge
import io.github.ksvxydv.bunkmath.ui.components.StripeCard
import io.github.ksvxydv.bunkmath.ui.components.motion.BlurCrossfadeIcon
import io.github.ksvxydv.bunkmath.ui.components.motion.ExpandableSearchPill
import io.github.ksvxydv.bunkmath.ui.components.motion.LiquidHeartButton
import io.github.ksvxydv.bunkmath.ui.components.motion.MagneticContainer
import io.github.ksvxydv.bunkmath.ui.components.motion.OriginAwareMenuAnchor
import io.github.ksvxydv.bunkmath.ui.components.motion.OriginMenuAction
import io.github.ksvxydv.bunkmath.ui.components.motion.SkeletonHandoff
import io.github.ksvxydv.bunkmath.ui.components.motion.SubjectsSkeletonPlaceholder
import io.github.ksvxydv.bunkmath.ui.components.motion.rememberReducedMotion
import io.github.ksvxydv.bunkmath.ui.components.motion.rubberBandOverscroll
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import io.github.ksvxydv.bunkmath.ui.theme.CosmosPureWhite
import io.github.ksvxydv.bunkmath.ui.theme.LightCoolStone
import io.github.ksvxydv.bunkmath.ui.theme.LightHeroBorder
import io.github.ksvxydv.bunkmath.ui.theme.LightObsidianInk

/** Subjects tab listing active and archived courses with live eligibility bars, search, pinning, and standings. */
@Composable
fun SubjectsScreen(
    onAddSubject: () -> Unit,
    onEditSubject: (String) -> Unit,
    modifier: Modifier = Modifier,
    favoriteSubjectIds: Set<String> = emptySet(),
    onToggleFavorite: (String) -> Unit = {},
    onJoinMeeting: ((String) -> Unit)? = null,
    viewModel: SubjectsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.errorEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val normalizedQuery = searchQuery.trim()
    val filteredActive = remember(uiState.activeSubjects, normalizedQuery, favoriteSubjectIds) {
        val matching = if (normalizedQuery.isEmpty()) {
            uiState.activeSubjects
        } else {
            uiState.activeSubjects.filter { item ->
                item.subject.name.contains(normalizedQuery, ignoreCase = true) ||
                    (item.subject.code?.contains(normalizedQuery, ignoreCase = true) == true) ||
                    (item.subject.instructorName?.contains(normalizedQuery, ignoreCase = true) == true)
            }
        }
        matching.sortedByDescending { it.subject.id in favoriteSubjectIds }
    }
    val filteredArchived = remember(uiState.archivedSubjects, normalizedQuery) {
        if (normalizedQuery.isEmpty()) {
            uiState.archivedSubjects
        } else {
            uiState.archivedSubjects.filter { item ->
                item.subject.name.contains(normalizedQuery, ignoreCase = true) ||
                    (item.subject.code?.contains(normalizedQuery, ignoreCase = true) == true) ||
                    (item.subject.instructorName?.contains(normalizedQuery, ignoreCase = true) == true)
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            if (uiState.activeSemester != null) {
                MagneticContainer { innerModifier ->
                    BunkMathFloatingActionButton(onClick = onAddSubject) {
                        Icon(
                            imageVector = BunkMathIcons.Plus,
                            contentDescription = "Add Subject",
                            modifier = innerModifier,
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        SkeletonHandoff(
            isLoading = uiState.isLoading,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            skeleton = { SubjectsSkeletonPlaceholder() },
        ) {
            when {
                uiState.activeSubjects.isEmpty() && uiState.archivedSubjects.isEmpty() -> {
                    EmptySubjectsState(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .rubberBandOverscroll(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item(key = "subjects_controls") {
                            val labelAlpha by animateFloatAsState(
                                targetValue = if (searchExpanded) 0f else 1f,
                                animationSpec = tween(durationMillis = 120),
                                label = "subjects_count_alpha",
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BoxWithConstraints(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp),
                                ) {
                                    Text(
                                        text = "${uiState.activeSubjects.size} active ${if (uiState.activeSubjects.size == 1) "subject" else "subjects"}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = BunkMathThemeTokens.colors.muted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .graphicsLayer { alpha = labelAlpha },
                                    )

                                    ExpandableSearchPill(
                                        query = searchQuery,
                                        onQueryChange = { searchQuery = it },
                                        expanded = searchExpanded,
                                        onExpandedChange = { searchExpanded = it },
                                        expandedWidth = maxWidth,
                                        modifier = Modifier.align(Alignment.CenterEnd),
                                    )
                                }

                                if (uiState.archivedSubjects.isNotEmpty()) {
                                    val extColors = BunkMathThemeTokens.colors
                                    FilterChip(
                                        selected = uiState.showArchived,
                                        onClick = { viewModel.setShowArchived(!uiState.showArchived) },
                                        shape = CircleShape,
                                        colors = if (extColors.isDark) {
                                            FilterChipDefaults.filterChipColors()
                                        } else {
                                            FilterChipDefaults.filterChipColors(
                                                containerColor = CosmosPureWhite,
                                                labelColor = extColors.muted,
                                                selectedContainerColor = LightCoolStone,
                                                selectedLabelColor = LightObsidianInk,
                                            )
                                        },
                                        border = if (extColors.isDark) {
                                            FilterChipDefaults.filterChipBorder(
                                                enabled = true,
                                                selected = uiState.showArchived,
                                            )
                                        } else {
                                            FilterChipDefaults.filterChipBorder(
                                                enabled = true,
                                                selected = uiState.showArchived,
                                                borderColor = LightHeroBorder,
                                                selectedBorderColor = LightObsidianInk.copy(alpha = 0.25f),
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = "Archived (${uiState.archivedSubjects.size})",
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        },
                                    )
                                }
                            }
                        }

                        if (filteredActive.isEmpty()) {
                            item(key = "no_active_hint") {
                                StripeCard {
                                    Text(
                                        text = if (normalizedQuery.isNotEmpty()) {
                                            "No active subjects matching \"$normalizedQuery\"."
                                        } else {
                                            "All subjects are archived. Tap + to add a new subject or unarchive one below."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = BunkMathThemeTokens.colors.muted,
                                    )
                                }
                            }
                        } else {
                            items(
                                items = filteredActive,
                                key = { it.subject.id },
                            ) { item ->
                                SubjectCard(
                                    item = item,
                                    isFavorite = item.subject.id in favoriteSubjectIds,
                                    onToggleFavorite = { onToggleFavorite(item.subject.id) },
                                    onClick = { onEditSubject(item.subject.id) },
                                    onToggleArchive = {
                                        viewModel.setSubjectArchived(item.subject.id, true)
                                    },
                                    onJoinMeeting = MeetingUrlParser.parse(item.subject.meetingUrl)?.let { url ->
                                        onJoinMeeting?.let { handler -> { handler(url) } }
                                    },
                                )
                            }
                        }

                        if (uiState.showArchived && filteredArchived.isNotEmpty()) {
                            item(key = "archived_header") {
                                Text(
                                    text = "Archived",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = BunkMathThemeTokens.colors.muted,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                            items(
                                items = filteredArchived,
                                key = { "archived_${it.subject.id}" },
                            ) { item ->
                                SubjectCard(
                                    item = item,
                                    isFavorite = item.subject.id in favoriteSubjectIds,
                                    onToggleFavorite = { onToggleFavorite(item.subject.id) },
                                    onClick = { onEditSubject(item.subject.id) },
                                    onToggleArchive = {
                                        viewModel.setSubjectArchived(item.subject.id, false)
                                    },
                                    onJoinMeeting = MeetingUrlParser.parse(item.subject.meetingUrl)?.let { url ->
                                        onJoinMeeting?.let { handler -> { handler(url) } }
                                    },
                                )
                            }
                        }

                        item(key = "fab_spacer") {
                            Spacer(modifier = Modifier.height(96.dp))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SubjectCard(
    item: SubjectListItemUiState,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
    onToggleArchive: () -> Unit,
    onJoinMeeting: (() -> Unit)?,
) {
    val subject = item.subject
    val summary = item.summary
    val baselineUnits = item.baselines.sumOf { it.totalUnits }
    val extColors = BunkMathThemeTokens.colors
    val statusColors = BunkMathThemeTokens.statusColors
    val reducedMotion = rememberReducedMotion()
    val progressFraction = (summary.percentageHundredths ?: 0) / 10_000f
    var menuExpanded by remember { mutableStateOf(false) }
    var detailsExpanded by rememberSaveable(subject.id) { mutableStateOf(false) }

    val menuActions = remember(subject.id, subject.isArchived, onJoinMeeting) {
        buildList {
            add(
                OriginMenuAction(
                    label = "Edit Subject",
                    icon = BunkMathIcons.Edit,
                    onClick = onClick,
                ),
            )
            if (onJoinMeeting != null) {
                add(
                    OriginMenuAction(
                        label = "Join Meeting",
                        icon = BunkMathIcons.JoinMeeting,
                        onClick = onJoinMeeting,
                    ),
                )
            }
            add(
                OriginMenuAction(
                    label = if (subject.isArchived) "Unarchive" else "Archive",
                    icon = if (subject.isArchived) BunkMathIcons.Unarchive else BunkMathIcons.Archive,
                    isDestructive = !subject.isArchived,
                    onClick = onToggleArchive,
                ),
            )
        }
    }

    StripeCard(
        modifier = Modifier
            .testTag("subject_card_${subject.id}")
            .animateContentSize(
                animationSpec = if (reducedMotion) {
                    tween(durationMillis = 120)
                } else {
                    spring(dampingRatio = 0.8f, stiffness = 380f)
                },
            )
            .clickable(onClick = onClick),
        containerColor = if (subject.isArchived) extColors.subtleSurface else extColors.cardBackground,
        contentPadding = PaddingValues(start = 12.dp, end = 2.dp, top = 8.dp, bottom = 2.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .padding(bottom = 6.dp)
                        .width(4.dp)
                        .height(46.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(subject.colorArgb)),
                )

                Spacer(modifier = Modifier.width(10.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = subject.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = if (detailsExpanded) Int.MAX_VALUE else 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = BunkMathFormatters.formatPercentFromHundredths(summary.percentageHundredths),
                            style = BunkMathMetricText.Title,
                            color = if (summary.isOnTrack) {
                                statusColors.onPresentSoft
                            } else {
                                statusColors.onAbsentSoft
                            },
                            maxLines = 1,
                            softWrap = false,
                        )
                        Text(
                            text = "${summary.presentUnits}/${summary.totalCountedUnits}",
                            style = BunkMathMetricText.Code,
                            color = extColors.muted,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            subject.code?.let { code ->
                                Surface(
                                    shape = CircleShape,
                                    color = extColors.subtleSurface,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    border = BorderStroke(1.dp, extColors.border),
                                ) {
                                    Text(
                                        text = code,
                                        style = BunkMathMetricText.Code,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            StandingBadge(standing = summary.standing)
                        }
                        if (isFavorite) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFFF3B5C)),
                            )
                        }
                        IconButton(
                            onClick = { detailsExpanded = !detailsExpanded },
                            modifier = Modifier.testTag("subject_expand_${subject.id}"),
                        ) {
                            BlurCrossfadeIcon(
                                targetState = detailsExpanded,
                                contentDescription = if (detailsExpanded) "Collapse subject details" else "Expand subject details",
                                iconSize = 18.dp,
                                tint = extColors.muted,
                                iconProvider = { expanded ->
                                    if (expanded) BunkMathIcons.ChevronUp else BunkMathIcons.ChevronDown
                                },
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = detailsExpanded,
                enter = if (reducedMotion) {
                    fadeIn(tween(120))
                } else {
                    fadeIn(tween(durationMillis = 180, delayMillis = 60)) +
                        slideInVertically(tween(durationMillis = 180, delayMillis = 60)) { 12 }
                },
                exit = fadeOut(tween(durationMillis = 100)),
            ) {
                val subtitleParts = buildList {
                    subject.instructorName?.let { add(it) }
                    add(
                        if (item.hasCustomTarget) {
                            "Target ${item.effectiveTargetPercent}% (custom)"
                        } else {
                            "Target ${item.effectiveTargetPercent}%"
                        },
                    )
                    if (baselineUnits > 0) {
                        add("Baseline $baselineUnits")
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 10.dp, top = 4.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HorizontalDivider(color = extColors.border)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = subtitleParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = extColors.muted,
                            maxLines = 2,
                        )
                        if (MeetingUrlParser.parse(subject.meetingUrl) != null) {
                            Icon(
                                imageVector = BunkMathIcons.Link,
                                contentDescription = "Has meeting link",
                                tint = extColors.cyanHighlight,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    if (summary.totalCountedUnits > 0L) {
                        AttendanceEligibilityBar(
                            progressFraction = progressFraction,
                            targetPercent = item.effectiveTargetPercent,
                            isOnTrack = summary.isOnTrack,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (summary.totalCountedUnits > 0L) {
                            Text(
                                text = "${summary.presentUnits} att · ${summary.absentUnits} miss",
                                style = BunkMathMetricText.Code,
                                color = extColors.muted,
                                maxLines = 1,
                                softWrap = false,
                            )
                        } else {
                            Text(
                                text = "Breakdown · Target ${item.effectiveTargetPercent}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = extColors.muted,
                            )
                        }
                        if (summary.excusedUnits > 0L || summary.cancelledUnits > 0L) {
                            Text(
                                text = buildList {
                                    if (summary.excusedUnits > 0L) add("${summary.excusedUnits} excused")
                                    if (summary.cancelledUnits > 0L) add("${summary.cancelledUnits} cancelled")
                                }.joinToString(" · "),
                                style = BunkMathMetricText.Code,
                                color = extColors.muted,
                            )
                        }
                    }
                    if (item.baselines.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            item.baselines.forEach { baseline ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    ComponentShortBadge(componentType = baseline.componentType)
                                    Text(
                                        text = "${baseline.attendedUnits}/${baseline.totalUnits} base",
                                        style = BunkMathMetricText.Code,
                                        color = extColors.muted,
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = onClick,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, extColors.border),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(BunkMathIcons.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Edit", style = MaterialTheme.typography.labelMedium)
                        }
                        if (onJoinMeeting != null) {
                            OutlinedButton(
                                onClick = onJoinMeeting,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, extColors.border),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                            ) {
                                Icon(BunkMathIcons.JoinMeeting, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Join", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        LiquidHeartButton(
                            liked = isFavorite,
                            onToggle = { onToggleFavorite() },
                            iconSize = 19.dp,
                        )
                        OriginAwareMenuAnchor(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            actions = menuActions,
                        ) {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(
                                    imageVector = BunkMathIcons.MoreHoriz,
                                    contentDescription = "Subject options",
                                    tint = extColors.muted,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptySubjectsState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            modifier = Modifier.size(72.dp),
            shape = CircleShape,
            color = BunkMathThemeTokens.colors.subtleSurface,
            contentColor = BunkMathThemeTokens.colors.cyanHighlight,
            border = BorderStroke(1.dp, BunkMathThemeTokens.colors.border),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = BunkMathIcons.SubjectsOutlined,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "No subjects yet",
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Tap + to add your courses, custom attendance targets, meeting links, and mid-semester baselines.",
            style = MaterialTheme.typography.bodyMedium,
            color = BunkMathThemeTokens.colors.muted,
        )
    }
}
