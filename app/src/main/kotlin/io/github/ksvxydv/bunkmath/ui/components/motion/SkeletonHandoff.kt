package io.github.ksvxydv.bunkmath.ui.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.ui.components.CosmicHeroPanel
import io.github.ksvxydv.bunkmath.ui.components.StripeCard
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens

private val RevealEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private const val COS_15 = 0.9659258f
private const val SIN_15 = 0.25881904f

/**
 * Transitions from a layout-matched loading [skeleton] into [content] via a single
 * 105-degree diagonal shimmer wipe that unveils the real content behind its leading edge,
 * unmounting the skeleton cleanly once the reveal completes.
 */
@Composable
fun SkeletonHandoff(
    isLoading: Boolean,
    skeleton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    revealDurationMs: Int = 520,
    onlyOnce: Boolean = true,
    content: @Composable () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    val extColors = BunkMathThemeTokens.colors

    var hasCompletedHandoff by rememberSaveable { mutableStateOf(false) }
    var wasEverLoading by remember { mutableStateOf(isLoading && !(onlyOnce && hasCompletedHandoff)) }
    if (isLoading && !(onlyOnce && hasCompletedHandoff)) {
        wasEverLoading = true
    }

    // If data was already available on first composition or initial handoff already completed,
    // render directly without replaying a skeleton flash on tab switches.
    if ((onlyOnce && hasCompletedHandoff) || (!isLoading && !wasEverLoading)) {
        Box(modifier = modifier) {
            content()
        }
        return
    }

    val revealProgress = remember { Animatable(if (isLoading) 0f else 1f) }
    var skeletonMounted by remember { mutableStateOf(isLoading) }

    LaunchedEffect(isLoading, reducedMotion) {
        if (isLoading) {
            skeletonMounted = true
            revealProgress.snapTo(0f)
        } else {
            skeletonMounted = true
            revealProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (reducedMotion) 150 else revealDurationMs,
                    easing = RevealEasing,
                ),
            )
            skeletonMounted = false
            hasCompletedHandoff = true
        }
    }

    val shimmerColor = if (extColors.isDark) {
        Color.White.copy(alpha = 0.16f)
    } else {
        Color.White.copy(alpha = 0.55f)
    }

    Box(modifier = modifier) {
        if (skeletonMounted) {
            val skeletonAlpha = if (reducedMotion) 1f - revealProgress.value else 1f
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = skeletonAlpha },
            ) {
                skeleton()
            }
        }

        if (!isLoading || revealProgress.value > 0f) {
            val p = revealProgress.value.coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (reducedMotion) {
                            alpha = p
                        } else if (p < 0.999f) {
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                    }
                    .drawWithContent {
                        if (reducedMotion || p >= 0.999f) {
                            drawContent()
                            return@drawWithContent
                        }

                        drawContent()

                        val maxDot = size.width * COS_15 + size.height * SIN_15
                        val bandWidth = (maxDot * 0.18f).coerceAtLeast(1f)
                        val headDist = (-bandWidth) + p * (maxDot + 2f * bandWidth)

                        val maskStart = Offset(
                            x = (headDist - bandWidth) * COS_15,
                            y = (headDist - bandWidth) * SIN_15,
                        )
                        val maskEnd = Offset(
                            x = headDist * COS_15,
                            y = headDist * SIN_15,
                        )
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(Color.Black, Color.Transparent),
                                start = maskStart,
                                end = maskEnd,
                                tileMode = TileMode.Clamp,
                            ),
                            blendMode = BlendMode.DstIn,
                        )

                        // Leading-edge shimmer highlight riding along the reveal sweep
                        val shimmerStart = Offset(
                            x = (headDist - bandWidth * 1.15f) * COS_15,
                            y = (headDist - bandWidth * 1.15f) * SIN_15,
                        )
                        val shimmerEnd = Offset(
                            x = (headDist + bandWidth * 0.25f) * COS_15,
                            y = (headDist + bandWidth * 0.25f) * SIN_15,
                        )
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(Color.Transparent, shimmerColor, Color.Transparent),
                                start = shimmerStart,
                                end = shimmerEnd,
                                tileMode = TileMode.Clamp,
                            ),
                        )
                    },
            ) {
                content()
            }
        }
    }
}

/** Shared animated diagonal shimmer brush for skeleton placeholders. */
@Composable
fun rememberSkeletonShimmerBrush(onDarkHero: Boolean = false): Brush {
    val reducedMotion = rememberReducedMotion()
    val extColors = BunkMathThemeTokens.colors
    val base = when {
        onDarkHero && extColors.isDark -> Color(0xFF1A1D24)
        onDarkHero && !extColors.isDark -> Color(0xFFE3E8F2)
        extColors.isDark -> Color(0xFF15171E)
        else -> Color(0xFFE9ECEF)
    }
    val highlight = when {
        onDarkHero && extColors.isDark -> Color(0xFF282D38)
        onDarkHero && !extColors.isDark -> Color(0xFFF1F5FB)
        extColors.isDark -> Color(0xFF222632)
        else -> Color(0xFFF5F6F8)
    }

    if (reducedMotion) {
        return Brush.linearGradient(listOf(base, base))
    }

    val transition = rememberInfiniteTransition(label = "skeleton_shimmer")
    val shift by transition.animateFloat(
        initialValue = -400f,
        targetValue = 1200f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1350, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "skeleton_shimmer_shift",
    )
    return Brush.linearGradient(
        colors = listOf(base, highlight, base),
        start = Offset(shift, 0f),
        end = Offset(shift + 380f, 120f),
    )
}

@Composable
fun SkeletonBone(
    modifier: Modifier = Modifier,
    height: Dp = 14.dp,
    cornerRadius: Dp = 6.dp,
    brush: Brush = rememberSkeletonShimmerBrush(),
) {
    Box(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(cornerRadius))
            .background(brush),
    )
}

/**
 * Line-height-matched skeleton bone that reserves the exact rendered `style.lineHeight`
 * so multi-line stacks never accumulate vertical drift relative to real [Text].
 */
@Composable
fun SkeletonTextBone(
    style: TextStyle,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 6.dp,
    brush: Brush = rememberSkeletonShimmerBrush(),
) {
    val density = LocalDensity.current
    val lineHeightDp = with(density) { style.lineHeight.toDp() }
    val fontHeightDp = with(density) { style.fontSize.toDp() }
    Box(
        modifier = modifier.height(lineHeightDp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(fontHeightDp.coerceAtMost(lineHeightDp))
                .clip(RoundedCornerShape(cornerRadius))
                .background(brush),
        )
    }
}

@Composable
private fun standingBadgeHeightDp(): Dp {
    val codeLineHeight = with(LocalDensity.current) { BunkMathMetricText.Code.lineHeight.toDp() }
    return codeLineHeight + 8.dp
}

/** Layout-matched skeleton for TodayScreen (hero ring card + header + two class cards). */
@Composable
fun TodaySkeletonPlaceholder(modifier: Modifier = Modifier) {
    val brush = rememberSkeletonShimmerBrush()
    val heroBrush = rememberSkeletonShimmerBrush(onDarkHero = true)
    val badgeHeight = standingBadgeHeightDp()
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CosmicHeroPanel(contentPadding = PaddingValues(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Box(
                    modifier = Modifier.size(112.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokeWidth = 8.dp.toPx()
                        val inset = strokeWidth / 2f + 4.dp.toPx()
                        val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                        drawArc(
                            brush = heroBrush,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                        )
                    }
                    SkeletonTextBone(
                        style = BunkMathMetricText.Title,
                        modifier = Modifier.width(52.dp),
                        brush = heroBrush,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    SkeletonTextBone(
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.fillMaxWidth(0.42f),
                        brush = heroBrush,
                    )
                    SkeletonTextBone(
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.fillMaxWidth(0.84f),
                        brush = heroBrush,
                    )
                    SkeletonTextBone(
                        style = BunkMathMetricText.Code,
                        modifier = Modifier.fillMaxWidth(0.68f),
                        brush = heroBrush,
                    )
                    SkeletonBone(
                        modifier = Modifier.fillMaxWidth(),
                        height = 8.dp,
                        cornerRadius = 4.dp,
                        brush = heroBrush,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SkeletonBone(
                            modifier = Modifier.width(108.dp),
                            height = badgeHeight,
                            cornerRadius = 99.dp,
                            brush = heroBrush,
                        )
                        SkeletonTextBone(
                            style = BunkMathMetricText.Code,
                            modifier = Modifier.width(64.dp),
                            brush = heroBrush,
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            SkeletonTextBone(
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.width(156.dp),
                brush = brush,
            )
            SkeletonTextBone(
                style = BunkMathMetricText.Code,
                modifier = Modifier.width(64.dp),
                brush = brush,
            )
        }
        repeat(2) {
            TodaySlotSkeletonCard(brush = brush)
        }
    }
}

/** Layout-matched skeleton for SubjectsScreen (48dp controls row + subject cards). */
@Composable
fun SubjectsSkeletonPlaceholder(modifier: Modifier = Modifier) {
    val brush = rememberSkeletonShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            SkeletonTextBone(
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .width(112.dp)
                    .align(Alignment.CenterStart),
                brush = brush,
            )
            SkeletonBone(
                modifier = Modifier
                    .size(48.dp)
                    .align(Alignment.CenterEnd),
                height = 48.dp,
                cornerRadius = 24.dp,
                brush = brush,
            )
        }
        repeat(3) {
            SubjectSkeletonCard(brush = brush)
        }
    }
}

/** Layout-matched skeleton for AnalyticsScreen (hero banner + subject chips + trend card). */
@Composable
fun AnalyticsSkeletonPlaceholder(modifier: Modifier = Modifier) {
    val brush = rememberSkeletonShimmerBrush()
    val heroBrush = rememberSkeletonShimmerBrush(onDarkHero = true)
    val badgeHeight = standingBadgeHeightDp()
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CosmicHeroPanel(contentPadding = PaddingValues(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        SkeletonTextBone(
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.fillMaxWidth(0.45f),
                            brush = heroBrush,
                        )
                        SkeletonTextBone(
                            style = BunkMathMetricText.DigitalDisplay,
                            modifier = Modifier.fillMaxWidth(0.42f),
                            brush = heroBrush,
                        )
                        SkeletonTextBone(
                            style = BunkMathMetricText.Code,
                            modifier = Modifier.fillMaxWidth(0.85f),
                            brush = heroBrush,
                        )
                    }
                    SkeletonBone(
                        modifier = Modifier.width(114.dp),
                        height = badgeHeight,
                        cornerRadius = 99.dp,
                        brush = heroBrush,
                    )
                }
                SkeletonBone(
                    modifier = Modifier.fillMaxWidth(),
                    height = 8.dp,
                    cornerRadius = 4.dp,
                    brush = heroBrush,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) {
                // FilterChip reserves a 48dp minimum interactive height around its 32dp pill
                Box(
                    modifier = Modifier.height(48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    SkeletonBone(
                        modifier = Modifier.width(108.dp),
                        height = 32.dp,
                        cornerRadius = 99.dp,
                        brush = brush,
                    )
                }
            }
        }
        StripeCard(contentPadding = PaddingValues(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SkeletonBone(
                            modifier = Modifier.size(12.dp),
                            height = 12.dp,
                            cornerRadius = 6.dp,
                            brush = brush,
                        )
                        Column {
                            SkeletonTextBone(
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.fillMaxWidth(0.60f),
                                brush = brush,
                            )
                            SkeletonTextBone(
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.fillMaxWidth(0.85f),
                                brush = brush,
                            )
                        }
                    }
                    SkeletonBone(
                        modifier = Modifier.width(104.dp),
                        height = badgeHeight,
                        cornerRadius = 99.dp,
                        brush = brush,
                    )
                }
                // GlidingSegmentedControl: 38dp min tab box + 3dp top/bottom padding = 44dp
                SkeletonBone(
                    modifier = Modifier.fillMaxWidth(),
                    height = 44.dp,
                    cornerRadius = 10.dp,
                    brush = brush,
                )
                SkeletonBone(
                    modifier = Modifier.fillMaxWidth(),
                    height = 220.dp,
                    cornerRadius = 8.dp,
                    brush = brush,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SkeletonTextBone(
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.width(120.dp),
                        brush = brush,
                    )
                    SkeletonTextBone(
                        style = BunkMathMetricText.Code,
                        modifier = Modifier.width(96.dp),
                        brush = brush,
                    )
                }
            }
        }
    }
}

@Composable
private fun TodaySlotSkeletonCard(brush: Brush) {
    val codeLineHeight = with(LocalDensity.current) { BunkMathMetricText.Code.lineHeight.toDp() }
    val componentBadgeHeight = codeLineHeight + 6.dp
    val badgeHeight = codeLineHeight + 8.dp
    StripeCard(contentPadding = PaddingValues(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SkeletonBone(
                    modifier = Modifier.width(4.dp),
                    height = 44.dp,
                    cornerRadius = 2.dp,
                    brush = brush,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SkeletonTextBone(
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.fillMaxWidth(0.68f),
                        brush = brush,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SkeletonBone(
                            modifier = Modifier.width(34.dp),
                            height = componentBadgeHeight,
                            cornerRadius = 99.dp,
                            brush = brush,
                        )
                        SkeletonTextBone(
                            style = BunkMathMetricText.Code,
                            modifier = Modifier.width(110.dp),
                            brush = brush,
                        )
                    }
                }
                SkeletonTextBone(
                    style = BunkMathMetricText.Title,
                    modifier = Modifier.width(56.dp),
                    brush = brush,
                )
            }
            SkeletonBone(
                modifier = Modifier.fillMaxWidth(),
                height = 8.dp,
                cornerRadius = 4.dp,
                brush = brush,
            )
            SkeletonBone(
                modifier = Modifier.width(118.dp),
                height = badgeHeight,
                cornerRadius = 99.dp,
                brush = brush,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(4) {
                    // FilterChip reserves 48dp minimum interactive height around its 32dp pill
                    Box(
                        modifier = Modifier.height(48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        SkeletonBone(
                            modifier = Modifier.width(68.dp),
                            height = 32.dp,
                            cornerRadius = 99.dp,
                            brush = brush,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SubjectSkeletonCard(brush: Brush) {
    val codeLineHeight = with(LocalDensity.current) { BunkMathMetricText.Code.lineHeight.toDp() }
    val codeChipHeight = codeLineHeight + 4.dp
    val badgeHeight = codeLineHeight + 8.dp
    StripeCard(contentPadding = PaddingValues(20.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SkeletonBone(
                    modifier = Modifier.width(4.dp),
                    height = 54.dp,
                    cornerRadius = 2.dp,
                    brush = brush,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SkeletonTextBone(
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.fillMaxWidth(0.72f),
                        brush = brush,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SkeletonBone(
                            modifier = Modifier.width(64.dp),
                            height = codeChipHeight,
                            cornerRadius = 99.dp,
                            brush = brush,
                        )
                        SkeletonTextBone(
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth(0.58f),
                            brush = brush,
                        )
                    }
                }
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    SkeletonTextBone(
                        style = BunkMathMetricText.Title,
                        modifier = Modifier.width(56.dp),
                        brush = brush,
                    )
                    SkeletonTextBone(
                        style = BunkMathMetricText.Code,
                        modifier = Modifier.width(72.dp),
                        brush = brush,
                    )
                }
            }
            SkeletonBone(
                modifier = Modifier.fillMaxWidth(),
                height = 8.dp,
                cornerRadius = 4.dp,
                brush = brush,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SkeletonBone(
                        modifier = Modifier.width(118.dp),
                        height = badgeHeight,
                        cornerRadius = 99.dp,
                        brush = brush,
                    )
                    SkeletonTextBone(
                        style = BunkMathMetricText.Code,
                        modifier = Modifier.width(88.dp),
                        brush = brush,
                    )
                }
                // Matches the 3 trailing 48dp touch-target buttons (expand chevron, heart, overflow)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    repeat(3) {
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            SkeletonBone(
                                modifier = Modifier.size(20.dp),
                                height = 20.dp,
                                cornerRadius = 10.dp,
                                brush = brush,
                            )
                        }
                    }
                }
            }
        }
    }
}
