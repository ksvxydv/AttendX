package io.github.ksvxydv.bunkmath.ui.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.ksvxydv.bunkmath.data.preferences.ThemeMode
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassTokens
import io.github.ksvxydv.bunkmath.ui.components.rememberCurrentDarkMix
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import io.github.ksvxydv.bunkmath.ui.theme.LightObsidianInk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure, deterministic math driving the single-progress (`p`: `0f` = Light, `1f` = Dark)
 * liquid-glass solar-eclipse theme toggle.
 *
 * Every visual stage, lighting curve, and theme color mix is a pure function of [p] so
 * Dark -> Light is the exact mathematical reverse of Light -> Dark with zero bounce or squash.
 */
object EclipseToggleMath {
    const val TOGGLE_DURATION_MS: Long = 1150L

    const val TRACK_WIDTH_DP: Float = 156f
    const val TRACK_HEIGHT_DP: Float = 68f
    const val THUMB_WIDTH_FRACTION: Float = 0.47f
    const val THUMB_HEIGHT_FRACTION: Float = 0.87f
    const val THUMB_CENTER_LIGHT_FRACTION: Float = 0.26f
    const val THUMB_CENTER_DARK_FRACTION: Float = 0.74f

    const val ECLIPSE_DIAMETER_HEIGHT_FRACTION: Float = 0.30f
    const val ECLIPSE_RIM_DP: Float = 1.5f
    const val SUN_MAX_SCALE: Float = 1.28f
    const val INACTIVE_SUN_MAX_ALPHA: Float = 0.65f

    private const val T_EASE_OUT_SPLIT = 0.38f
    private const val T_LINGER_END = 0.58f
    private const val P_ECLIPSE_START = 0.50f
    private const val P_ECLIPSE_END = 0.55f

    private const val THEME_MIX_SEGMENT = 0.25f
    private val THEME_MIX_Y = floatArrayOf(0.00f, 0.24f, 0.60f, 0.84f, 1.00f)
    // C1 monotone cubic Hermite slopes for knots 0.00, 0.25, 0.50, 0.75, 1.00.
    private val THEME_MIX_M = floatArrayOf(0.00f, 1.20f, 1.20f, 0.80f, 0.00f)

    /**
     * Smooth, strictly monotonic C1 cubic Hermite theme mix spanning the full `0f..1f` thumb travel:
     * - `0.00f` -> `0.00f` (exact Monochrome Light)
     * - `0.25f` -> `0.24f` (soft afternoon dimming)
     * - `0.50f` -> `0.60f` (deep Eclipse Twilight)
     * - `0.75f` -> `0.84f` (deepening dusk)
     * - `1.00f` -> `1.00f` (exact Obsidian Dark)
     */
    fun themeMix(p: Float): Float {
        val x = p.coerceIn(0f, 1f)
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        val segment = (x / THEME_MIX_SEGMENT).toInt().coerceIn(0, THEME_MIX_Y.size - 2)
        val x0 = segment * THEME_MIX_SEGMENT
        val t = ((x - x0) / THEME_MIX_SEGMENT).coerceIn(0f, 1f)
        val t2 = t * t
        val t3 = t2 * t
        val h00 = 2f * t3 - 3f * t2 + 1f
        val h10 = t3 - 2f * t2 + t
        val h01 = -2f * t3 + 3f * t2
        val h11 = t3 - t2
        val y0 = THEME_MIX_Y[segment]
        val y1 = THEME_MIX_Y[segment + 1]
        val m0 = THEME_MIX_M[segment] * THEME_MIX_SEGMENT
        val m1 = THEME_MIX_M[segment + 1] * THEME_MIX_SEGMENT
        return (h00 * y0 + h10 * m0 + h01 * y1 + h11 * m1).coerceIn(0f, 1f)
    }

    /**
     * High-contrast foreground ink mix derived from `surfaceMix` (`darkThemeMix`).
     * Uses smoothstep over `[0.35f, 0.55f]` so text and icons flip crisply from dark ink to
     * light ink before Eclipse Twilight totality (`p = 0.50f`, `surfaceMix = 0.60f`).
     */
    fun foregroundMix(surfaceMix: Float): Float =
        smoothstep(stage(surfaceMix, 0.35f, 0.55f))

    /**
     * Pure-monochrome corona glow intensity behind the thumb during totality.
     * Smoothly fades in across `0.35..0.45`, peaks at `1f` across `0.45..0.55`,
     * and fades back to `0f` across `0.55..0.65`.
     */
    fun totalityCoronaAlpha(p: Float): Float {
        val x = p.coerceIn(0f, 1f)
        return when {
            x <= 0.35f || x >= 0.65f -> 0f
            x < 0.45f -> smoothstep((x - 0.35f) / 0.10f)
            x <= 0.55f -> 1f
            else -> smoothstep((0.65f - x) / 0.10f)
        }
    }

    /**
     * Maps normalized animation time `t` in `[0, 1]` to progress `p` in `[0, 1]`:
     * - `0.00..0.38`: symmetric cubic ease-in-out (`p: 0.00 -> 0.50`)
     * - `0.38..0.58`: slow linear eclipse linger (`p: 0.50 -> 0.55`)
     * - `0.58..1.00`: symmetric cubic ease-in-out (`p: 0.55 -> 1.00`)
     */
    fun progressForNormalizedTime(t: Float): Float {
        val u = t.coerceIn(0f, 1f)
        return when {
            u <= T_EASE_OUT_SPLIT -> {
                val local = u / T_EASE_OUT_SPLIT
                lerp(0f, P_ECLIPSE_START, symmetricEaseInOut(local))
            }
            u <= T_LINGER_END -> {
                val local = (u - T_EASE_OUT_SPLIT) / (T_LINGER_END - T_EASE_OUT_SPLIT)
                lerp(P_ECLIPSE_START, P_ECLIPSE_END, local)
            }
            else -> {
                val local = (u - T_LINGER_END) / (1f - T_LINGER_END)
                lerp(P_ECLIPSE_END, 1f, symmetricEaseInOut(local))
            }
        }
    }

    /**
     * Exact reverse mapping for Dark -> Light playback (`t` in `[0, 1]` progresses from `1 -> 0`
     * with the eclipse linger occurring over the identical `p in [0.50, 0.55]` window).
     */
    fun reverseProgressForNormalizedTime(t: Float): Float =
        progressForNormalizedTime(1f - t.coerceIn(0f, 1f))

    /** Inverts [progressForNormalizedTime] so mid-flight taps and drag releases continue smoothly. */
    fun normalizedTimeForProgress(p: Float): Float {
        val target = p.coerceIn(0f, 1f)
        if (target == 0f) return 0f
        if (target == 1f) return 1f
        if (target in P_ECLIPSE_START..P_ECLIPSE_END) {
            val local = (target - P_ECLIPSE_START) / (P_ECLIPSE_END - P_ECLIPSE_START)
            return lerp(T_EASE_OUT_SPLIT, T_LINGER_END, local)
        }
        var low: Float
        var high: Float
        if (target < P_ECLIPSE_START) {
            low = 0f
            high = T_EASE_OUT_SPLIT
        } else {
            low = T_LINGER_END
            high = 1f
        }
        repeat(28) {
            val mid = (low + high) * 0.5f
            if (progressForNormalizedTime(mid) < target) {
                low = mid
            } else {
                high = mid
            }
        }
        return (low + high) * 0.5f
    }

    /** Thumb center X as a fraction of track width `W`. */
    fun thumbCenterXFraction(p: Float): Float =
        lerp(THUMB_CENTER_LIGHT_FRACTION, THUMB_CENTER_DARK_FRACTION, p.coerceIn(0f, 1f))

    /** Inactive moon on the right: fades `1 -> 0` across `p = 0.00..0.30`. */
    fun inactiveMoonAlpha(p: Float): Float = 1f - stage(p, 0.00f, 0.30f)

    /** Active sun scale: `1.00 -> 1.28` across `p = 0.00..0.30`, then holds at `1.28`. */
    fun activeSunScale(p: Float): Float = lerp(1.00f, SUN_MAX_SCALE, stage(p, 0.00f, 0.30f))

    /** Sun ray color shift to bright white: `0 -> 1` across `p = 0.30..0.40`. */
    fun sunRayWhiteMix(p: Float): Float = stage(p, 0.30f, 0.40f)

    /** Sun ray retraction: `1 -> 0` across `p = 0.40..0.50`. */
    fun rayLengthFactor(p: Float): Float = 1f - stage(p, 0.40f, 0.50f)

    /** Total eclipse bright rim reveal: `0 -> 1` across `p = 0.40..0.50`. */
    fun eclipseRingMix(p: Float): Float = stage(p, 0.40f, 0.50f)

    /**
     * Subtle dark backing inside the thumb across `p = 0.30..0.55` so white sun rays and
     * the eclipse ring stay crisp when scrubbing slowly near Light mode.
     */
    fun eclipseBackingAlpha(p: Float): Float {
        val x = p.coerceIn(0f, 1f)
        return when {
            x <= 0.30f -> 0f
            x < 0.35f -> (x - 0.30f) / 0.05f
            x <= 0.50f -> 1f
            x < 0.55f -> 1f - (x - 0.50f) / 0.05f
            else -> 0f
        }
    }

    /** Diamond-ring glint bead & faint halo across `p = 0.45..0.55` (peaks at `p = 0.50`). */
    fun glintAlpha(p: Float): Float {
        val x = p.coerceIn(0f, 1f)
        if (x <= 0.45f || x >= 0.55f) return 0f
        val local = (x - 0.45f) / 0.10f
        return sin(local * PI).toFloat().coerceIn(0f, 1f)
    }

    /** Occluder slide progress from concentric eclipse ring (`0f`) to crescent moon (`1f`). */
    fun crescentMorph(p: Float): Float = stage(p, 0.55f, 0.80f)

    /** Inactive hollow sun on the left: fades `0 -> 0.65` across `p = 0.65..0.90`. */
    fun inactiveSunAlpha(p: Float): Float = INACTIVE_SUN_MAX_ALPHA * stage(p, 0.65f, 0.90f)

    /** Determines settle target after drag release, respecting fling velocity direction. */
    fun resolveDragSettleDark(
        currentP: Float,
        velocityX: Float,
        flingVelocityThreshold: Float,
    ): Boolean = when {
        velocityX > flingVelocityThreshold -> true
        velocityX < -flingVelocityThreshold -> false
        else -> currentP.coerceIn(0f, 1f) >= 0.5f
    }

    private fun stage(p: Float, start: Float, end: Float): Float {
        if (end <= start) return if (p >= end) 1f else 0f
        return ((p - start) / (end - start)).coerceIn(0f, 1f)
    }

    private fun smoothstep(u: Float): Float {
        val x = u.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    private fun symmetricEaseInOut(u: Float): Float {
        val x = u.coerceIn(0f, 1f)
        return if (x < 0.5f) {
            4f * x * x * x
        } else {
            val inv = -2f * x + 2f
            1f - (inv * inv * inv) * 0.5f
        }
    }

    private fun lerp(start: Float, stop: Float, fraction: Float): Float =
        start + (stop - start) * fraction
}

/**
 * Coordinates the live interpolated theme mix (`0f` = exact Light, `1f` = exact Dark) at the root
 * [io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme] level without Activity recreation.
 */
@Stable
class ThemeTransitionController(initialDark: Boolean) {
    /** Non-null only while a scrub or transition is actively driving theme colors. */
    var overrideThemeMix: Float? by mutableStateOf(null)
        private set

    private var _activeProgress by mutableFloatStateOf(if (initialDark) 1f else 0f)
    val activeProgress: Float get() = _activeProgress

    fun updateFromProgress(p: Float) {
        val clamped = p.coerceIn(0f, 1f)
        _activeProgress = clamped
        overrideThemeMix = EclipseToggleMath.themeMix(clamped)
    }

    fun snapAndClear(dark: Boolean) {
        _activeProgress = if (dark) 1f else 0f
        overrideThemeMix = null
    }
}

val LocalThemeTransitionController = compositionLocalOf<ThemeTransitionController?> { null }

/**
 * Full Appearance control combining the single-progress liquid-glass Day/Night eclipse toggle
 * with a compact `"Follow system"` chip underneath while preserving BunkMath's 3-state [ThemeMode].
 */
@Composable
fun EclipseAppearanceControl(
    themeMode: ThemeMode,
    systemDark: Boolean,
    onCommitThemeMode: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val themeController = LocalThemeTransitionController.current

    val committedDisplayedDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    // Tracks an uncommitted target mode while a tap/drag/system animation is in flight so the
    // "Follow system" chip updates immediately while DataStore persistence happens once on settle.
    var pendingMode by remember { mutableStateOf<ThemeMode?>(null) }
    var targetDark by remember { mutableStateOf(committedDisplayedDark) }
    var isDragging by remember { mutableStateOf(false) }

    val progress = remember { mutableFloatStateOf(if (committedDisplayedDark) 1f else 0f) }
    var animJob by remember { mutableStateOf<Job?>(null) }
    var lastObservedSystemDark by remember { mutableStateOf(systemDark) }
    var lastObservedThemeMode by remember { mutableStateOf(themeMode) }

    val currentOnCommit by rememberUpdatedState(onCommitThemeMode)
    val currentThemeMode by rememberUpdatedState(themeMode)
    val currentSystemDark by rememberUpdatedState(systemDark)
    val currentReducedMotion by rememberUpdatedState(reducedMotion)

    fun syncThemeMix(p: Float) {
        themeController?.updateFromProgress(p)
    }

    fun clearThemeMixAtRest(dark: Boolean) {
        themeController?.snapAndClear(dark)
    }

    fun commitPendingModeIfAny(snapToTarget: Boolean) {
        val modeToCommit = pendingMode ?: return
        pendingMode = null
        val destDark = when (modeToCommit) {
            ThemeMode.SYSTEM -> currentSystemDark
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
        targetDark = destDark
        if (snapToTarget) {
            animJob?.cancel()
            animJob = null
            progress.floatValue = if (destDark) 1f else 0f
            clearThemeMixAtRest(destDark)
        }
        currentOnCommit(modeToCommit)
    }

    fun animateTo(
        destDark: Boolean,
        modeToPersistOnComplete: ThemeMode?,
    ) {
        animJob?.cancel()
        animJob = null
        targetDark = destDark
        pendingMode = modeToPersistOnComplete

        val destP = if (destDark) 1f else 0f
        if (currentReducedMotion) {
            progress.floatValue = destP
            clearThemeMixAtRest(destDark)
            val mode = pendingMode
            pendingMode = null
            if (mode != null) {
                currentOnCommit(mode)
            }
            return
        }

        val startP = progress.floatValue.coerceIn(0f, 1f)
        if (abs(destP - startP) < 0.001f) {
            clearThemeMixAtRest(destDark)
            val mode = pendingMode
            pendingMode = null
            if (mode != null) {
                currentOnCommit(mode)
            }
            return
        }

        val tStart = EclipseToggleMath.normalizedTimeForProgress(startP)
        val tEnd = if (destDark) 1f else 0f
        val durationMs = (abs(tEnd - tStart) * EclipseToggleMath.TOGGLE_DURATION_MS)
            .roundToInt()
            .coerceAtLeast(1)

        animJob = scope.launch {
            val timeDriver = Animatable(tStart)
            try {
                syncThemeMix(startP)
                timeDriver.animateTo(
                    targetValue = tEnd,
                    animationSpec = tween(durationMillis = durationMs, easing = LinearEasing),
                ) {
                    val mappedP = EclipseToggleMath.progressForNormalizedTime(value)
                    progress.floatValue = mappedP
                    syncThemeMix(mappedP)
                }
                progress.floatValue = destP
                clearThemeMixAtRest(destDark)
                val mode = pendingMode
                pendingMode = null
                if (mode != null) {
                    currentOnCommit(mode)
                }
            } catch (_: CancellationException) {
                // Interrupted by mid-flight reversal, drag, dispose, or backgrounding.
            }
        }
    }

    // Respond to system theme flips while Follow system is active and visible.
    LaunchedEffect(systemDark, themeMode) {
        val systemChanged = systemDark != lastObservedSystemDark
        val modeChangedExternally = themeMode != lastObservedThemeMode
        lastObservedSystemDark = systemDark
        lastObservedThemeMode = themeMode

        if (isDragging) return@LaunchedEffect

        val effectiveMode = pendingMode ?: themeMode
        if (systemChanged && effectiveMode == ThemeMode.SYSTEM) {
            animateTo(destDark = systemDark, modeToPersistOnComplete = pendingMode)
        } else if (modeChangedExternally && pendingMode == null && animJob?.isActive != true) {
            val resolved = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            targetDark = resolved
            if (abs(progress.floatValue - (if (resolved) 1f else 0f)) > 0.001f) {
                animateTo(destDark = resolved, modeToPersistOnComplete = null)
            } else {
                clearThemeMixAtRest(resolved)
            }
        }
    }

    // Commit any pending target cleanly when backgrounding or leaving Settings.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                if (pendingMode != null) {
                    commitPendingModeIfAny(snapToTarget = true)
                } else if (animJob?.isActive == true) {
                    animJob?.cancel()
                    animJob = null
                    progress.floatValue = if (targetDark) 1f else 0f
                    clearThemeMixAtRest(targetDark)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (pendingMode != null) {
                commitPendingModeIfAny(snapToTarget = true)
            } else {
                animJob?.cancel()
                animJob = null
                clearThemeMixAtRest(
                    when (currentThemeMode) {
                        ThemeMode.SYSTEM -> currentSystemDark
                        ThemeMode.LIGHT -> false
                        ThemeMode.DARK -> true
                    },
                )
            }
        }
    }

    val effectiveFollowSystem = (pendingMode ?: themeMode) == ThemeMode.SYSTEM
    val effectiveDark = if (pendingMode != null || animJob?.isActive == true) {
        targetDark
    } else {
        committedDisplayedDark
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EclipseThemeToggle(
            progressProvider = { progress.floatValue },
            isDarkTarget = effectiveDark,
            followSystemActive = effectiveFollowSystem,
            onToggle = {
                val nextDark = !effectiveDark
                val nextMode = if (nextDark) ThemeMode.DARK else ThemeMode.LIGHT
                animateTo(destDark = nextDark, modeToPersistOnComplete = nextMode)
            },
            onDragStart = {
                animJob?.cancel()
                animJob = null
                isDragging = true
            },
            onDragDelta = { deltaFraction ->
                val scrubbed = (progress.floatValue + deltaFraction).coerceIn(0f, 1f)
                progress.floatValue = scrubbed
                syncThemeMix(scrubbed)
            },
            onDragEnd = { velocityX, flingThresholdPx ->
                isDragging = false
                val currentP = progress.floatValue
                val destDark = EclipseToggleMath.resolveDragSettleDark(
                    currentP = currentP,
                    velocityX = velocityX,
                    flingVelocityThreshold = flingThresholdPx,
                )
                val switchedTheme = destDark != committedDisplayedDark
                val modeToPersist = if (switchedTheme || pendingMode != null) {
                    if (destDark) ThemeMode.DARK else ThemeMode.LIGHT
                } else {
                    null
                }
                animateTo(destDark = destDark, modeToPersistOnComplete = modeToPersist)
            },
        )

        FollowSystemChip(
            selected = effectiveFollowSystem,
            onClick = {
                if (effectiveFollowSystem) {
                    // Turning Follow system OFF keeps the currently displayed theme.
                    val keepMode = if (effectiveDark) ThemeMode.DARK else ThemeMode.LIGHT
                    pendingMode = null
                    animJob?.cancel()
                    animJob = null
                    progress.floatValue = if (effectiveDark) 1f else 0f
                    clearThemeMixAtRest(effectiveDark)
                    currentOnCommit(keepMode)
                } else {
                    // Turning Follow system ON animates to systemDark if needed, then persists SYSTEM once.
                    if (effectiveDark == systemDark && abs(progress.floatValue - (if (systemDark) 1f else 0f)) < 0.001f) {
                        pendingMode = null
                        clearThemeMixAtRest(systemDark)
                        currentOnCommit(ThemeMode.SYSTEM)
                    } else {
                        animateTo(destDark = systemDark, modeToPersistOnComplete = ThemeMode.SYSTEM)
                    }
                }
            },
        )
    }
}

/**
 * Pure-Canvas liquid-glass monochrome solar-eclipse Day/Night toggle (`156dp × 68dp`).
 * Works identically on `minSdk = 26` without API 31+ blur or AGSL.
 */
@Composable
fun EclipseThemeToggle(
    progressProvider: () -> Float,
    isDarkTarget: Boolean,
    followSystemActive: Boolean,
    onToggle: () -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (deltaFraction: Float) -> Unit,
    onDragEnd: (velocityX: Float, flingThresholdPx: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val trackWidthDp = EclipseToggleMath.TRACK_WIDTH_DP.dp
    val trackHeightDp = EclipseToggleMath.TRACK_HEIGHT_DP.dp
    val travelPx = with(density) {
        (trackWidthDp * (EclipseToggleMath.THUMB_CENTER_DARK_FRACTION - EclipseToggleMath.THUMB_CENTER_LIGHT_FRACTION)).toPx()
    }
    val flingThresholdPx = with(density) { 260.dp.toPx() }
    val interactionSource = remember { MutableInteractionSource() }

    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDragDelta by rememberUpdatedState(onDragDelta)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)

    // Reusable Path objects to avoid per-frame allocations during 60-120fps eclipse morphs.
    val trackClipPath = remember { Path() }
    val thumbClipPath = remember { Path() }
    val outerMoonPath = remember { Path() }
    val occluderMoonPath = remember { Path() }
    val resultMoonPath = remember { Path() }

    val a11yStateDescription = when {
        followSystemActive && isDarkTarget -> "Dark, following system"
        followSystemActive -> "Light, following system"
        isDarkTarget -> "Dark"
        else -> "Light"
    }

    Box(
        modifier = modifier
            .size(width = trackWidthDp, height = trackHeightDp)
            .clip(CircleShape)
            .semantics {
                contentDescription = "Dark theme"
                stateDescription = a11yStateDescription
                toggleableState = if (isDarkTarget) ToggleableState.On else ToggleableState.Off
            }
            .toggleable(
                value = isDarkTarget,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch,
                onValueChange = { onToggle() },
            )
            .pointerInput(travelPx, flingThresholdPx) {
                val velocityTracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = {
                        velocityTracker.resetTracking()
                        currentOnDragStart()
                    },
                    onDragCancel = {
                        currentOnDragEnd(0f, flingThresholdPx)
                    },
                    onDragEnd = {
                        val vx = velocityTracker.calculateVelocity().x
                        currentOnDragEnd(vx, flingThresholdPx)
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        if (travelPx > 0f) {
                            currentOnDragDelta(dragAmount / travelPx)
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(width = trackWidthDp, height = trackHeightDp)) {
            val p = progressProvider().coerceIn(0f, 1f)
            val g = EclipseToggleMath.themeMix(p)
            val w = size.width
            val h = size.height
            val trackRadius = h * 0.5f

            val thumbW = w * EclipseToggleMath.THUMB_WIDTH_FRACTION
            val thumbH = h * EclipseToggleMath.THUMB_HEIGHT_FRACTION
            val thumbRadius = thumbH * 0.5f
            val thumbCenterX = w * EclipseToggleMath.thumbCenterXFraction(p)
            val thumbCenterY = h * 0.5f
            val thumbLeft = thumbCenterX - thumbW * 0.5f
            val thumbTop = thumbCenterY - thumbH * 0.5f

            // 1. Track (recessed milky white glass in Light <-> smoky obsidian glass in Dark)
            drawGlassTrack(
                w = w,
                h = h,
                trackRadius = trackRadius,
                glassDarkMix = g,
                trackClipPath = trackClipPath,
            )

            // 2. Inactive moon on the right slot (0.74W) — fades 1 -> 0 across p = 0.00..0.30
            val inactiveMoonAlpha = EclipseToggleMath.inactiveMoonAlpha(p)
            if (inactiveMoonAlpha > 0.005f) {
                val moonColor = lerp(LightObsidianInk, Color.White, g)
                val moonRadius = h * 0.128f
                drawHollowCrescent(
                    center = Offset(w * EclipseToggleMath.THUMB_CENTER_DARK_FRACTION, h * 0.5f),
                    radius = moonRadius,
                    strokeWidth = 1.45.dp.toPx(),
                    color = moonColor.copy(alpha = 0.62f * inactiveMoonAlpha),
                    outerPath = outerMoonPath,
                    occluderPath = occluderMoonPath,
                    resultPath = resultMoonPath,
                )
            }

            // 3. Inactive hollow sun on the left slot (0.26W) — fades 0 -> 0.65 across p = 0.65..0.90
            val inactiveSunAlpha = EclipseToggleMath.inactiveSunAlpha(p)
            if (inactiveSunAlpha > 0.005f) {
                val sunColor = lerp(LightObsidianInk, Color.White, g)
                drawInactiveHollowSun(
                    center = Offset(w * EclipseToggleMath.THUMB_CENTER_LIGHT_FRACTION, h * 0.5f),
                    coreRadius = h * 0.072f,
                    rayInnerOffset = h * 0.032f,
                    rayLength = h * 0.052f,
                    strokeWidth = 1.35.dp.toPx(),
                    color = sunColor.copy(alpha = inactiveSunAlpha),
                )
            }

            // 4. Subtle monochrome silver-white corona glow behind the thumb during totality (0.35..0.65)
            val coronaAlpha = EclipseToggleMath.totalityCoronaAlpha(p)
            if (coronaAlpha > 0.005f) {
                val coronaRadius = thumbW * 0.82f
                val coronaCenter = Offset(thumbCenterX, thumbCenterY)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.42f * coronaAlpha),
                            Color(0xFFE4E4E7).copy(alpha = 0.18f * coronaAlpha),
                            Color(0xFFC8C8CE).copy(alpha = 0.05f * coronaAlpha),
                            Color.Transparent,
                        ),
                        center = coronaCenter,
                        radius = coronaRadius,
                    ),
                    radius = coronaRadius,
                    center = coronaCenter,
                )
            }

            // 5. Liquid glass thumb (0.47W × 0.87H)
            drawGlassThumb(
                left = thumbLeft,
                top = thumbTop,
                width = thumbW,
                height = thumbH,
                cornerRadius = thumbRadius,
                glassDarkMix = g,
                eclipseBackingAlpha = EclipseToggleMath.eclipseBackingAlpha(p),
                thumbClipPath = thumbClipPath,
            )

            // 6. Active morphing Sun -> Total Eclipse -> Diamond Ring -> Crescent Moon
            drawActiveCelestialIcon(
                center = Offset(thumbCenterX, thumbCenterY),
                trackHeight = h,
                p = p,
                outerPath = outerMoonPath,
                occluderPath = occluderMoonPath,
                resultPath = resultMoonPath,
            )
        }
    }
}

@Composable
private fun FollowSystemChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extColors = BunkMathThemeTokens.colors
    val darkMix = rememberCurrentDarkMix()
    val chipColors = ObsidianGlassTokens.resolveChipColors(
        selected = selected,
        darkMix = darkMix,
        unselectedBorder = extColors.border,
    )
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onSurface
    } else {
        extColors.muted
    }
    val dotColor = if (selected) {
        if (extColors.isDark) Color.White else LightObsidianInk
    } else {
        extColors.muted.copy(alpha = 0.5f)
    }

    // Visual chip stays compact while outer Box preserves a 48dp minimum touch target.
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .toggleable(
                value = selected,
                role = Role.Checkbox,
                onValueChange = { onClick() },
            )
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = chipColors.containerColor,
            contentColor = contentColor,
            border = BorderStroke(1.dp, chipColors.borderColor),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Canvas(modifier = Modifier.size(6.dp)) {
                    drawCircle(color = dotColor)
                }
                Text(
                    text = "Follow system",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = contentColor,
                )
            }
        }
    }
}

private fun DrawScope.drawGlassTrack(
    w: Float,
    h: Float,
    trackRadius: Float,
    glassDarkMix: Float,
    trackClipPath: Path,
) {
    val corner = CornerRadius(trackRadius, trackRadius)
    val style = ObsidianGlassTokens.resolveTrack(glassDarkMix)

    // Soft outer drop shadow (prominent in Light mode, subtle grounding shadow in Dark mode)
    drawRoundRect(
        color = Color.Black.copy(alpha = style.shadowAmbientAlpha),
        topLeft = Offset(0f, style.shadowAmbientOffsetYDp.dp.toPx()),
        size = Size(w, h),
        cornerRadius = corner,
    )
    drawRoundRect(
        color = Color.Black.copy(alpha = style.shadowKeyAlpha),
        topLeft = Offset(0f, style.shadowKeyOffsetYDp.dp.toPx()),
        size = Size(w, h),
        cornerRadius = corner,
    )

    // Main track body gradient
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(style.fillTop, style.fillMid, style.fillBottom),
            startY = 0f,
            endY = h,
        ),
        topLeft = Offset.Zero,
        size = Size(w, h),
        cornerRadius = corner,
    )

    // Recessed inner shadows & bottom specular lip clipped to track pill
    trackClipPath.reset()
    trackClipPath.addRoundRect(
        androidx.compose.ui.geometry.RoundRect(
            left = 0f,
            top = 0f,
            right = w,
            bottom = h,
            cornerRadius = corner,
        ),
    )
    clipPath(trackClipPath) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(style.innerTopShade, Color.Transparent),
                startY = 0f,
                endY = h * 0.30f,
            ),
            topLeft = Offset.Zero,
            size = Size(w, h * 0.30f),
        )
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, style.innerBottomGlow),
                startY = h * 0.72f,
                endY = h,
            ),
            topLeft = Offset(0f, h * 0.72f),
            size = Size(w, h * 0.28f),
        )
    }

    // Thin outer specular rim
    val borderStrokePx = style.rimWidthDp.dp.toPx()
    val half = borderStrokePx * 0.5f
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(style.rimTop, style.rimMid, style.rimBottom),
            startY = 0f,
            endY = h,
        ),
        topLeft = Offset(half, half),
        size = Size(w - borderStrokePx, h - borderStrokePx),
        cornerRadius = CornerRadius(trackRadius - half, trackRadius - half),
        style = Stroke(width = borderStrokePx),
    )
}

private fun DrawScope.drawGlassThumb(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    cornerRadius: Float,
    glassDarkMix: Float,
    eclipseBackingAlpha: Float,
    thumbClipPath: Path,
) {
    val corner = CornerRadius(cornerRadius, cornerRadius)
    val style = ObsidianGlassTokens.resolve(
        level = ObsidianGlassLevel.Control,
        darkMix = glassDarkMix,
    )

    // Grounded soft drop shadow beneath thumb
    drawRoundRect(
        color = Color.Black.copy(alpha = style.shadowAmbientAlpha),
        topLeft = Offset(left, top + style.shadowAmbientOffsetYDp.dp.toPx()),
        size = Size(width, height),
        cornerRadius = corner,
    )
    drawRoundRect(
        color = Color.Black.copy(alpha = style.shadowKeyAlpha),
        topLeft = Offset(left, top + style.shadowOffsetYDp.dp.toPx()),
        size = Size(width, height),
        cornerRadius = corner,
    )

    // Thumb liquid glass body fill
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(style.fillTop, style.fillMid, style.fillBottom),
            startY = top,
            endY = top + height,
        ),
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = corner,
    )

    // Internal specular sheen + subtle dark backing for eclipse legibility near Light mode
    thumbClipPath.reset()
    thumbClipPath.addRoundRect(
        androidx.compose.ui.geometry.RoundRect(
            left = left,
            top = top,
            right = left + width,
            bottom = top + height,
            cornerRadius = corner,
        ),
    )
    clipPath(thumbClipPath) {
        val sheenCenter = Offset(left + width * 0.36f, top + height * 0.14f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(style.sheenColor, Color.Transparent),
                center = sheenCenter,
                radius = width * 0.72f,
            ),
            radius = width * 0.72f,
            center = sheenCenter,
        )

        if (eclipseBackingAlpha > 0.005f) {
            val backingCenter = Offset(left + width * 0.5f, top + height * 0.5f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF0A0B0E).copy(alpha = 0.78f * eclipseBackingAlpha),
                        Color(0xFF0A0B0E).copy(alpha = 0.42f * eclipseBackingAlpha),
                        Color.Transparent,
                    ),
                    center = backingCenter,
                    radius = height * 0.48f,
                ),
                radius = height * 0.48f,
                center = backingCenter,
            )
        }

        // Faint lower bounce rim inside glass
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, style.bottomGlowColor),
                startY = top + height * 0.76f,
                endY = top + height,
            ),
            topLeft = Offset(left, top + height * 0.76f),
            size = Size(width, height * 0.24f),
        )
    }

    // Crisp liquid-glass specular rim
    val rimPx = style.rimWidthDp.dp.toPx()
    val halfRim = rimPx * 0.5f
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(style.rimTopLeft, style.rimMid, style.rimBottomRight),
            startY = top,
            endY = top + height,
        ),
        topLeft = Offset(left + halfRim, top + halfRim),
        size = Size(width - rimPx, height - rimPx),
        cornerRadius = CornerRadius(cornerRadius - halfRim, cornerRadius - halfRim),
        style = Stroke(width = rimPx),
    )
}

/**
 * Standalone monochrome celestial icon reusing the exact 8-ray Sun (Light) and Crescent Moon (Dark)
 * geometry drawn inside [EclipseThemeToggle].
 *
 * Smoothly crossfades between Sun and Crescent Moon as [darkMix] transitions across `0f..1f`
 * with monochrome foreground ink (white in Dark, obsidian in Light).
 */
@Composable
fun EclipseCelestialGlyph(
    darkMix: Float,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = lerp(LightObsidianInk, Color.White, EclipseToggleMath.foregroundMix(darkMix)),
) {
    val outerPath = remember { Path() }
    val occluderPath = remember { Path() }
    val resultPath = remember { Path() }

    Canvas(modifier = modifier.size(size)) {
        val d = kotlin.math.min(this.size.width, this.size.height)
        val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
        val moonMix = EclipseToggleMath.foregroundMix(darkMix.coerceIn(0f, 1f))
        val sunAlpha = 1f - moonMix

        if (sunAlpha > 0.005f) {
            val coreRadius = d * 0.21f
            val rayGap = d * 0.085f
            val rayLength = d * 0.125f
            val rayStroke = (d * 0.075f).coerceAtLeast(1.dp.toPx())
            val sunColor = tint.copy(alpha = tint.alpha * sunAlpha)

            drawCircle(
                color = sunColor,
                radius = coreRadius,
                center = center,
            )
            drawEightSunRays(
                center = center,
                startR = coreRadius + rayGap,
                endR = coreRadius + rayGap + rayLength,
                strokeWidth = rayStroke,
                color = sunColor,
            )
        }

        if (moonMix > 0.005f) {
            val moonRadius = d * 0.36f
            buildCrescentMoonPath(
                center = center,
                radius = moonRadius,
                occluderRadius = moonRadius * 0.85f,
                slideDistance = moonRadius * 0.50f,
                outerPath = outerPath,
                occluderPath = occluderPath,
                resultPath = resultPath,
            )
            drawPath(
                path = resultPath,
                color = tint.copy(alpha = tint.alpha * moonMix),
            )
        }
    }
}

private fun DrawScope.drawEightSunRays(
    center: Offset,
    startR: Float,
    endR: Float,
    strokeWidth: Float,
    color: Color,
) {
    for (i in 0 until 8) {
        val angle = i * (PI / 4.0)
        val dx = cos(angle).toFloat()
        val dy = sin(angle).toFloat()
        drawLine(
            color = color,
            start = Offset(center.x + dx * startR, center.y + dy * startR),
            end = Offset(center.x + dx * endR, center.y + dy * endR),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )
    }
}

private fun buildCrescentMoonPath(
    center: Offset,
    radius: Float,
    occluderRadius: Float,
    slideDistance: Float,
    outerPath: Path,
    occluderPath: Path,
    resultPath: Path,
) {
    // Upper-right (~1:30 o'clock) slide axis matches the diamond-ring glint position.
    val angleRad = -42.0 * (PI / 180.0)
    val occCenter = Offset(
        center.x + (cos(angleRad) * slideDistance).toFloat(),
        center.y + (sin(angleRad) * slideDistance).toFloat(),
    )

    outerPath.reset()
    outerPath.addOval(Rect(center = center, radius = radius))
    occluderPath.reset()
    occluderPath.addOval(Rect(center = occCenter, radius = occluderRadius))
    resultPath.reset()
    resultPath.op(outerPath, occluderPath, PathOperation.Difference)
}

private fun DrawScope.drawActiveCelestialIcon(
    center: Offset,
    trackHeight: Float,
    p: Float,
    outerPath: Path,
    occluderPath: Path,
    resultPath: Path,
) {
    val eclipseRadius = trackHeight * (EclipseToggleMath.ECLIPSE_DIAMETER_HEIGHT_FRACTION * 0.5f)
    val baseCoreRadius = eclipseRadius / EclipseToggleMath.SUN_MAX_SCALE
    val sunScale = EclipseToggleMath.activeSunScale(p)
    val coreRadius = baseCoreRadius * sunScale
    val rimWidthPx = EclipseToggleMath.ECLIPSE_RIM_DP.dp.toPx()

    // A. Sun rays (0.00..0.50): scale 1.00 -> 1.28, turn white 0.30..0.40, retract 0.40..0.50
    val rayFactor = EclipseToggleMath.rayLengthFactor(p)
    if (rayFactor > 0.005f) {
        val rayColor = lerp(LightObsidianInk, Color.White, EclipseToggleMath.sunRayWhiteMix(p))
        val rayStrokeWidth = (2.1.dp.toPx() * lerpFloat(1f, 1.12f, (sunScale - 1f) / 0.28f))
            .coerceAtLeast(1.dp.toPx())
        val rayGap = trackHeight * 0.036f * sunScale
        val rayLength = trackHeight * 0.056f * sunScale * rayFactor
        val startR = coreRadius + rayGap
        val endR = startR + rayLength

        drawEightSunRays(
            center = center,
            startR = startR,
            endR = endR,
            strokeWidth = rayStrokeWidth,
            color = rayColor,
        )
    }

    // B. Dark sun core -> Total eclipse ring -> Clean crescent moon (zero visible dark dot)
    if (p <= 0.50f) {
        drawCircle(
            color = LightObsidianInk,
            radius = coreRadius,
            center = center,
        )
        val ringMix = EclipseToggleMath.eclipseRingMix(p)
        if (ringMix > 0.005f) {
            drawCircle(
                color = Color.White.copy(alpha = ringMix),
                radius = (eclipseRadius - rimWidthPx * 0.5f).coerceAtLeast(1f),
                center = center,
                style = Stroke(width = rimWidthPx),
            )
        }
    } else {
        // p in (0.50, 1.00]: PathOperation.Difference morphs the exact 1.5dp eclipse ring into a crescent.
        val morph = EclipseToggleMath.crescentMorph(p)
        val occluderRadius = lerpFloat(eclipseRadius - rimWidthPx, eclipseRadius * 0.85f, morph)
            .coerceAtLeast(0.5f)
        val slideDistance = eclipseRadius * 0.50f * morph
        buildCrescentMoonPath(
            center = center,
            radius = eclipseRadius,
            occluderRadius = occluderRadius,
            slideDistance = slideDistance,
            outerPath = outerPath,
            occluderPath = occluderPath,
            resultPath = resultPath,
        )

        drawPath(
            path = resultPath,
            color = Color.White,
        )
    }

    // C. Diamond-ring glint bead & faint halo at ~1:30 o'clock (0.45..0.55)
    val glint = EclipseToggleMath.glintAlpha(p)
    if (glint > 0.005f) {
        val angleRad = -42.0 * (PI / 180.0)
        val rimMid = eclipseRadius - rimWidthPx * 0.5f
        val glintCenter = Offset(
            center.x + (cos(angleRad) * rimMid).toFloat(),
            center.y + (sin(angleRad) * rimMid).toFloat(),
        )
        val haloRadius = 6.5.dp.toPx()
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.42f * glint),
                    Color.White.copy(alpha = 0.12f * glint),
                    Color.Transparent,
                ),
                center = glintCenter,
                radius = haloRadius,
            ),
            radius = haloRadius,
            center = glintCenter,
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.96f * glint),
            radius = 1.9.dp.toPx(),
            center = glintCenter,
        )
        val flareArm = 3.8.dp.toPx() * (0.6f + 0.4f * glint)
        val flareStroke = 0.75.dp.toPx()
        drawLine(
            color = Color.White.copy(alpha = 0.55f * glint),
            start = Offset(glintCenter.x - flareArm, glintCenter.y),
            end = Offset(glintCenter.x + flareArm, glintCenter.y),
            strokeWidth = flareStroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color.White.copy(alpha = 0.55f * glint),
            start = Offset(glintCenter.x, glintCenter.y - flareArm),
            end = Offset(glintCenter.x, glintCenter.y + flareArm),
            strokeWidth = flareStroke,
            cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawHollowCrescent(
    center: Offset,
    radius: Float,
    strokeWidth: Float,
    color: Color,
    outerPath: Path,
    occluderPath: Path,
    resultPath: Path,
) {
    buildCrescentMoonPath(
        center = center,
        radius = radius,
        occluderRadius = radius * 0.85f,
        slideDistance = radius * 0.50f,
        outerPath = outerPath,
        occluderPath = occluderPath,
        resultPath = resultPath,
    )

    drawPath(
        path = resultPath,
        color = color,
        style = Stroke(width = strokeWidth),
    )
}

private fun DrawScope.drawInactiveHollowSun(
    center: Offset,
    coreRadius: Float,
    rayInnerOffset: Float,
    rayLength: Float,
    strokeWidth: Float,
    color: Color,
) {
    drawCircle(
        color = color,
        radius = coreRadius,
        center = center,
        style = Stroke(width = strokeWidth),
    )
    val startR = coreRadius + rayInnerOffset
    drawEightSunRays(
        center = center,
        startR = startR,
        endR = startR + rayLength,
        strokeWidth = strokeWidth,
        color = color,
    )
}

private fun lerpFloat(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction
