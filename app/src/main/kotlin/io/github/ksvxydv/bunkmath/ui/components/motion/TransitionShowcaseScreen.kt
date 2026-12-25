package io.github.ksvxydv.bunkmath.ui.components.motion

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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.BunkMathModalBottomSheet
import io.github.ksvxydv.bunkmath.ui.components.StripeCard
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import kotlinx.coroutines.delay

/**
 * Interactive playground allowing all 10 high-craft transitions to be tested
 * in isolation across both Light and Dark themes.
 */
@Composable
fun TransitionShowcaseScreen(modifier: Modifier = Modifier) {
    val extColors = BunkMathThemeTokens.colors
    val statusColors = BunkMathThemeTokens.statusColors

    var switchChecked by remember { mutableStateOf(false) }
    var holdConfirmCount by remember { mutableIntStateOf(0) }
    var magneticClicks by remember { mutableIntStateOf(0) }
    var selectedPeriodIndex by remember { mutableIntStateOf(0) }
    var skeletonLoading by remember { mutableStateOf(false) }
    var uploadBusy by remember { mutableStateOf(false) }
    var uploadProgress by remember { mutableFloatStateOf(0f) }
    var menuExpanded by remember { mutableStateOf(false) }
    var lastMenuAction by remember { mutableStateOf("None") }
    var searchQuery by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    var sliderValue by remember { mutableIntStateOf(75) }
    var heartLiked by remember { mutableStateOf(false) }
    var pulseState by remember { mutableStateOf(PulseConfirmState.IDLE) }
    var sameElementExpanded by remember { mutableStateOf(false) }
    var blurIconState by remember { mutableIntStateOf(0) }
    var maskReplayTick by remember { mutableIntStateOf(0) }
    var showFocusDemoSheet by remember { mutableStateOf(false) }
    val reducedMotion = rememberReducedMotion()

    LaunchedEffect(skeletonLoading) {
        if (skeletonLoading) {
            delay(1100L)
            skeletonLoading = false
        }
    }

    LaunchedEffect(uploadBusy) {
        if (uploadBusy) {
            uploadProgress = 0f
            for (step in 1..20) {
                delay(75L)
                uploadProgress = step / 20f
            }
            uploadBusy = false
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .rubberBandOverscroll(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "intro") {
            Text(
                text = "Interactive isolation lab for BunkMath's physics-driven transitions and high-craft UX primitives.",
                style = MaterialTheme.typography.bodyMedium,
                color = extColors.muted,
            )
        }

        item(key = "1_toggle_squash") {
            ShowcaseCard(
                index = "01",
                title = "Toggle Squash",
                description = "Thumb stretches inward into a capsule mid-flight with spring physics and never clips padding.",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (switchChecked) "State: ON" else "State: OFF",
                        style = BunkMathMetricText.Code,
                        color = extColors.muted,
                    )
                    SquashSwitch(
                        checked = switchChecked,
                        onCheckedChange = { switchChecked = it },
                    )
                }
            }
        }

        item(key = "2_hold_to_confirm") {
            ShowcaseCard(
                index = "02",
                title = "Hold to Confirm",
                description = "Linear 1.15s fill with per-pixel letter contrast inversion; releasing early drains smoothly.",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HoldToConfirmButton(
                        text = "Hold to delete",
                        icon = BunkMathIcons.Delete,
                        onConfirm = { holdConfirmCount++ },
                    )
                    Text(
                        text = "Confirmed: $holdConfirmCount",
                        style = BunkMathMetricText.Code,
                        color = extColors.muted,
                    )
                }
            }
        }

        item(key = "3_magnetic_button") {
            ShowcaseCard(
                index = "03",
                title = "Magnetic Button",
                description = "Layered cursor parallax on mouse/stylus hover (0.20x container, +0.15x label) and spring press on touch.",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MagneticContainer { innerModifier ->
                        Button(
                            onClick = { magneticClicks++ },
                            shape = CircleShape,
                        ) {
                            Text(
                                text = "Get started →",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = innerModifier,
                            )
                        }
                    }
                    Text(
                        text = "Taps: $magneticClicks",
                        style = BunkMathMetricText.Code,
                        color = extColors.muted,
                    )
                }
            }
        }

        item(key = "4_tab_pill_glide") {
            ShowcaseCard(
                index = "04",
                title = "Tab Pill Glide",
                description = "Leading pill edge shoots out first while the trailing edge catches up cleanly.",
            ) {
                val periods = listOf("Day", "Week", "Month", "Year")
                GlidingSegmentedControl(
                    options = periods,
                    selectedIndex = selectedPeriodIndex,
                    onSelect = { index, _ -> selectedPeriodIndex = index },
                    labelProvider = { it },
                )
            }
        }

        item(key = "5_skeleton_handoff") {
            ShowcaseCard(
                index = "05",
                title = "Skeleton Handoff",
                description = "Diagonal 105° shimmer sweep unveils the real card behind its leading edge with zero hard cut.",
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SkeletonHandoff(
                        isLoading = skeletonLoading,
                        onlyOnce = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(82.dp),
                        skeleton = {
                            Surface(
                                modifier = Modifier.fillMaxSize(),
                                shape = RoundedCornerShape(8.dp),
                                color = extColors.subtleSurface,
                                border = BorderStroke(1.dp, extColors.border),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    SkeletonBone(modifier = Modifier.size(32.dp), height = 32.dp, cornerRadius = 16.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        SkeletonTextBone(
                                            style = MaterialTheme.typography.titleSmall,
                                            modifier = Modifier.fillMaxWidth(0.62f),
                                        )
                                        SkeletonTextBone(
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.fillMaxWidth(0.85f),
                                        )
                                    }
                                }
                            }
                        },
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            shape = RoundedCornerShape(8.dp),
                            color = statusColors.presentSoftContainer,
                            border = BorderStroke(1.dp, statusColors.presentAccent.copy(alpha = 0.35f)),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = BunkMathIcons.CheckCircle,
                                    contentDescription = null,
                                    tint = statusColors.onPresentSoft,
                                    modifier = Modifier.size(32.dp),
                                )
                                Column {
                                    Text(
                                        text = "Operating Systems · 88.4%",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = statusColors.onPresentSoft,
                                    )
                                    Text(
                                        text = "Safe · can skip 4 upcoming classes",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = statusColors.onPresentSoft,
                                    )
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { skeletonLoading = true },
                        enabled = !skeletonLoading,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(if (skeletonLoading) "Loading…" else "Replay Skeleton Handoff")
                    }
                }
            }
        }

        item(key = "6_button_to_progress") {
            ShowcaseCard(
                index = "06",
                title = "Button to Progress",
                description = "Container morphs from pill button into a horizontal progress bar, hits 100%, and morphs back.",
            ) {
                MorphingProgressButton(
                    label = "Upload Backup →",
                    isBusy = uploadBusy,
                    progress = if (uploadBusy) uploadProgress else null,
                    onClick = { uploadBusy = true },
                )
            }
        }

        item(key = "7_origin_aware_menu") {
            ShowcaseCard(
                index = "07",
                title = "Origin-Aware Menu",
                description = "Menu scales directly out of the trigger button's anchor corner and collapses back on dismiss.",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Last action: $lastMenuAction",
                        style = BunkMathMetricText.Code,
                        color = extColors.muted,
                    )
                    OriginAwareMenuAnchor(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        actions = listOf(
                            OriginMenuAction("Edit Slot", BunkMathIcons.Edit) {
                                lastMenuAction = "Edit Slot"
                            },
                            OriginMenuAction("Join Meeting", BunkMathIcons.JoinMeeting) {
                                lastMenuAction = "Join Meeting"
                            },
                            OriginMenuAction("Remove", BunkMathIcons.Delete, isDestructive = true) {
                                lastMenuAction = "Remove"
                            },
                        ),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = extColors.subtleSurface,
                            border = BorderStroke(1.dp, extColors.border),
                        ) {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = BunkMathIcons.MoreHoriz,
                                    contentDescription = "Open context menu",
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "8_search_expand") {
            ShowcaseCard(
                index = "08",
                title = "Search Expand",
                description = "Circular icon unrolls into a pill search field; collapses on blur only when empty.",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ExpandableSearchPill(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        expanded = searchExpanded,
                        onExpandedChange = { searchExpanded = it },
                        expandedWidth = 260.dp,
                    )
                    if (!searchExpanded) {
                        Text(
                            text = "Tap icon to expand",
                            style = MaterialTheme.typography.bodySmall,
                            color = extColors.muted,
                        )
                    }
                }
            }
        }

        item(key = "9_velocity_tilt") {
            ShowcaseCard(
                index = "09",
                title = "Velocity Tilt",
                description = "Drag the thumb rapidly: the floating bubble swings opposite to drag velocity and settles upright.",
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Target Threshold", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "$sliderValue%",
                            style = BunkMathMetricText.Title,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(modifier = Modifier.height(22.dp))
                    VelocityTiltSlider(
                        value = sliderValue,
                        onValueChange = { sliderValue = it },
                        valueRange = 1..100,
                    )
                }
            }
        }

        item(key = "10_liquid_heart") {
            ShowcaseCard(
                index = "10",
                title = "Liquid Heart",
                description = "Tapping fills the heart bottom-up with a sloshing sinusoidal liquid wave and crisp stroke on top.",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (heartLiked) "Pinned Priority" else "Tap to fill",
                        style = BunkMathMetricText.Code,
                        color = extColors.muted,
                    )
                    LiquidHeartButton(
                        liked = heartLiked,
                        onToggle = { heartLiked = it },
                        iconSize = 30.dp,
                    )
                }
            }
        }

        item(key = "11_pulse_confirm") {
            ShowcaseCard(
                index = "11",
                title = "Pulse to Confirm",
                description = "Transitions to success fill, draws the checkmark stroke via pathTrim, and triggers a damped 1.04x pulse.",
            ) {
                PulseConfirmButton(
                    text = "Save Changes",
                    confirmedText = "Saved",
                    state = pulseState,
                    autoResetDelayMs = 1600L,
                    onAutoReset = { pulseState = PulseConfirmState.IDLE },
                    onClick = { pulseState = PulseConfirmState.CONFIRMED },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item(key = "12_expand_same_element") {
            ShowcaseCard(
                index = "12",
                title = "Expand the Same Element",
                description = "Same container grows with spring(0.8f, 380f) while keeping the header anchored top-left.",
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(
                            animationSpec = if (reducedMotion) {
                                tween(120)
                            } else {
                                spring(dampingRatio = 0.8f, stiffness = 380f)
                            },
                        )
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { sameElementExpanded = !sameElementExpanded },
                    shape = RoundedCornerShape(8.dp),
                    color = extColors.subtleSurface,
                    border = BorderStroke(1.dp, extColors.border),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "CS301 · Component Breakdown",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            BlurCrossfadeIcon(
                                targetState = sameElementExpanded,
                                contentDescription = "Toggle breakdown",
                                iconSize = 18.dp,
                                tint = extColors.muted,
                                iconProvider = { expanded ->
                                    if (expanded) BunkMathIcons.ChevronUp else BunkMathIcons.ChevronDown
                                },
                            )
                        }
                        AnimatedVisibility(
                            visible = sameElementExpanded,
                            enter = if (reducedMotion) {
                                fadeIn(tween(120))
                            } else {
                                fadeIn(tween(180, delayMillis = 60)) +
                                    slideInVertically(tween(180, delayMillis = 60)) { 12 }
                            },
                            exit = fadeOut(tween(100)),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                HorizontalDivider(color = extColors.border)
                                Text(
                                    text = "Lectures: 18/20 · Labs: 8/8 · Target: 75%",
                                    style = BunkMathMetricText.Code,
                                    color = extColors.muted,
                                )
                                Text(
                                    text = "Safe · can skip 4 upcoming classes.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = statusColors.onPresentSoft,
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "13_blur_crossfade_icon") {
            ShowcaseCard(
                index = "13",
                title = "Crossfade Icons with Scale + Blur",
                description = "200ms overlapping scale (0.82 <-> 1.0), opacity, and 4dp RenderEffect blur on Android 12+.",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val stateLabel = when (blurIconState % 3) {
                        0 -> "Active"
                        1 -> "Archived"
                        else -> "Confirmed"
                    }
                    Text(
                        text = "State: $stateLabel",
                        style = BunkMathMetricText.Code,
                        color = extColors.muted,
                    )
                    Surface(
                        shape = CircleShape,
                        color = extColors.subtleSurface,
                        border = BorderStroke(1.dp, extColors.border),
                    ) {
                        IconButton(onClick = { blurIconState++ }) {
                            BlurCrossfadeIcon(
                                targetState = blurIconState % 3,
                                contentDescription = "Cycle icon state",
                                iconSize = 22.dp,
                                tint = MaterialTheme.colorScheme.primary,
                                iconProvider = { idx ->
                                    when (idx) {
                                        0 -> BunkMathIcons.Archive
                                        1 -> BunkMathIcons.Unarchive
                                        else -> BunkMathIcons.CheckCircle
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        item(key = "14_rubber_band_overscroll") {
            ShowcaseCard(
                index = "14",
                title = "Rubber Band Overscroll",
                description = "Drag past the top or bottom edge of this list: damped exponential pull (48dp max) springs smoothly back to 0.",
            ) {
                Text(
                    text = "Active on this screen's LazyColumn · Disabled automatically under reduced motion.",
                    style = BunkMathMetricText.Code,
                    color = extColors.muted,
                )
            }
        }

        item(key = "15_masked_reveal") {
            ShowcaseCard(
                index = "15",
                title = "Reveal with Masks",
                description = "310ms directional clipRect wipe + subtle 8dp lift and soft opacity; never replays on scroll or tab switches.",
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    key(maskReplayTick) {
                        MaskedReveal(
                            replayKey = "showcase_mask_$maskReplayTick",
                            onlyOnce = false,
                        ) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(8.dp),
                                color = statusColors.cancelledSoftContainer,
                                border = BorderStroke(1.dp, extColors.cyanHighlight.copy(alpha = 0.35f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = BunkMathIcons.TodaySelected,
                                        contentDescription = null,
                                        tint = statusColors.onCancelledSoft,
                                    )
                                    Column {
                                        Text(
                                            text = "Hero Surface Unveiled",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = statusColors.onCancelledSoft,
                                        )
                                        Text(
                                            text = "Directional clip-mask wipe complete",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = statusColors.onCancelledSoft,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { maskReplayTick++ },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("Replay Mask Wipe")
                    }
                }
            }
        }

        item(key = "16_stage_focus") {
            ShowcaseCard(
                index = "16",
                title = "Stage the Focus",
                description = "Opening a modal dims the scrim (0.45 Light / 0.65 Dark) and steps the underlying shell back to 0.97x.",
            ) {
                OutlinedButton(
                    onClick = { showFocusDemoSheet = true },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text("Open Focus-Staged Sheet")
                }
            }
        }

        item(key = "bottom_spacer") {
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showFocusDemoSheet) {
        BunkMathModalBottomSheet(onDismissRequest = { showFocusDemoSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Focused Modal Surface",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    text = "Background content stepped back to 0.97x scale and dimmed behind the animated scrim while preserving upward-pull stability.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = extColors.muted,
                )
                PulseConfirmButton(
                    text = "Done",
                    onClick = { showFocusDemoSheet = false },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ShowcaseCard(
    index: String,
    title: String,
    description: String,
    content: @Composable () -> Unit,
) {
    val extColors = BunkMathThemeTokens.colors
    StripeCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = extColors.subtleSurface,
                    border = BorderStroke(1.dp, extColors.border),
                ) {
                    Text(
                        text = index,
                        style = BunkMathMetricText.Code,
                        color = if (extColors.isDark) extColors.cyanHighlight else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = extColors.muted,
            )
            Box(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}
