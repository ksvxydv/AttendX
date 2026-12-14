package io.github.ksvxydv.attendx.ui.subjects

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ksvxydv.attendx.ui.components.AttendanceEligibilityBar
import io.github.ksvxydv.attendx.ui.components.AttendXFormatters
import io.github.ksvxydv.attendx.ui.components.AttendXIcons
import io.github.ksvxydv.attendx.ui.components.StandingBadge
import io.github.ksvxydv.attendx.ui.components.StripeCard
import io.github.ksvxydv.attendx.ui.theme.AttendXMetricText
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens

/** Subjects tab listing active and archived courses with live eligibility bars and standings. */
@Composable
fun SubjectsScreen(
    onAddSubject: () -> Unit,
    onEditSubject: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SubjectsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        floatingActionButton = {
            if (uiState.activeSemester != null) {
                FloatingActionButton(
                    onClick = onAddSubject,
                    shape = RoundedCornerShape(8.dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    elevation = FloatingActionButtonDefaults.elevation(
                        defaultElevation = 0.dp,
                        pressedElevation = 0.dp,
                    ),
                ) {
                    Icon(
                        imageVector = AttendXIcons.Plus,
                        contentDescription = "Add Subject",
                    )
                }
            }
        },
    ) { innerPadding ->
        when {
            uiState.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            uiState.activeSubjects.isEmpty() && uiState.archivedSubjects.isEmpty() -> {
                EmptySubjectsState(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (uiState.archivedSubjects.isNotEmpty()) {
                        item(key = "archive_toggle") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${uiState.activeSubjects.size} active subjects",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AttendXThemeTokens.colors.muted,
                                )
                                FilterChip(
                                    selected = uiState.showArchived,
                                    onClick = { viewModel.setShowArchived(!uiState.showArchived) },
                                    shape = CircleShape,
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

                    if (uiState.activeSubjects.isEmpty()) {
                        item(key = "no_active_hint") {
                            StripeCard {
                                Text(
                                    text = "All subjects are archived. Tap + to add a new subject or unarchive one below.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AttendXThemeTokens.colors.muted,
                                )
                            }
                        }
                    } else {
                        items(
                            items = uiState.activeSubjects,
                            key = { it.subject.id },
                        ) { item ->
                            SubjectCard(
                                item = item,
                                onClick = { onEditSubject(item.subject.id) },
                                onToggleArchive = {
                                    viewModel.setSubjectArchived(item.subject.id, true)
                                },
                            )
                        }
                    }

                    if (uiState.showArchived && uiState.archivedSubjects.isNotEmpty()) {
                        item(key = "archived_header") {
                            Text(
                                text = "Archived",
                                style = MaterialTheme.typography.titleMedium,
                                color = AttendXThemeTokens.colors.muted,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        items(
                            items = uiState.archivedSubjects,
                            key = { "archived_${it.subject.id}" },
                        ) { item ->
                            SubjectCard(
                                item = item,
                                onClick = { onEditSubject(item.subject.id) },
                                onToggleArchive = {
                                    viewModel.setSubjectArchived(item.subject.id, false)
                                },
                            )
                        }
                    }

                    item(key = "fab_spacer") {
                        Spacer(modifier = Modifier.height(80.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SubjectCard(
    item: SubjectListItemUiState,
    onClick: () -> Unit,
    onToggleArchive: () -> Unit,
) {
    val subject = item.subject
    val summary = item.summary
    val baselineUnits = item.baselines.sumOf { it.totalUnits }
    val extColors = AttendXThemeTokens.colors
    val statusColors = AttendXThemeTokens.statusColors
    val progressFraction = (summary.percentageHundredths ?: 0) / 10_000f

    StripeCard(
        modifier = Modifier.clickable(onClick = onClick),
        containerColor = if (subject.isArchived) extColors.subtleSurface else extColors.cardBackground,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(54.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(subject.colorArgb)),
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = subject.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        subject.code?.let { code ->
                            Surface(
                                shape = CircleShape,
                                color = extColors.subtleSurface,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                border = BorderStroke(1.dp, extColors.border),
                            ) {
                                Text(
                                    text = code,
                                    style = AttendXMetricText.Code,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }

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
                    Text(
                        text = subtitleParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = extColors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = AttendXFormatters.formatPercentFromHundredths(summary.percentageHundredths),
                        style = AttendXMetricText.Title,
                        color = if (summary.isOnTrack) {
                            statusColors.onPresentSoft
                        } else {
                            statusColors.onAbsentSoft
                        },
                    )
                    Text(
                        text = "${summary.presentUnits}/${summary.totalCountedUnits} classes",
                        style = AttendXMetricText.Code,
                        color = extColors.muted,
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StandingBadge(standing = summary.standing)
                    if (summary.totalCountedUnits > 0L) {
                        Text(
                            text = "${summary.presentUnits} att · ${summary.absentUnits} miss",
                            style = AttendXMetricText.Code,
                            color = extColors.muted,
                        )
                    }
                    if (!subject.meetingUrl.isNullOrBlank()) {
                        Icon(
                            imageVector = AttendXIcons.Link,
                            contentDescription = "Has meeting link",
                            tint = extColors.cyanHighlight,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                IconButton(
                    onClick = onToggleArchive,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = if (subject.isArchived) {
                            AttendXIcons.Unarchive
                        } else {
                            AttendXIcons.Archive
                        },
                        contentDescription = if (subject.isArchived) "Unarchive" else "Archive",
                        tint = extColors.muted,
                        modifier = Modifier.size(18.dp),
                    )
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
            color = AttendXThemeTokens.colors.subtleSurface,
            contentColor = AttendXThemeTokens.colors.cyanHighlight,
            border = BorderStroke(1.dp, AttendXThemeTokens.colors.border),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = AttendXIcons.SubjectsOutlined,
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
            color = AttendXThemeTokens.colors.muted,
        )
    }
}
