package io.github.ksvxydv.bunkmath.ui.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.obsidianGlass
import io.github.ksvxydv.bunkmath.ui.components.rememberCurrentDarkMix
import io.github.ksvxydv.bunkmath.ui.theme.LightObsidianInk
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Circular 48dp search button that unrolls horizontally into a pill-shaped search input field.
 * The leading search icon keeps consistent start padding so it glides smoothly to the left edge
 * while the text field fades in and auto-focuses after width expansion completes.
 * Collapses on Escape, close button, or blur only when empty.
 */
@Composable
fun ExpandableSearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search subjects...",
    expandedWidth: Dp = 260.dp,
) {
    val reducedMotion = rememberReducedMotion()
    val darkMix = rememberCurrentDarkMix()
    val foregroundMix = EclipseToggleMath.foregroundMix(darkMix)
    val activeInk = lerp(LightObsidianInk, Color.White, foregroundMix)
    val mutedInk = lerp(
        LightObsidianInk.copy(alpha = 0.60f),
        Color.White.copy(alpha = 0.60f),
        foregroundMix,
    )
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    val expandDurationMs = if (reducedMotion) 150 else 280
    val pillWidth by animateDpAsState(
        targetValue = if (expanded) expandedWidth else 48.dp,
        animationSpec = tween(
            durationMillis = expandDurationMs,
            easing = FastOutSlowInEasing,
        ),
        label = "search_expand_width",
    )

    val contentAlpha = remember { Animatable(if (expanded) 1f else 0f) }
    var hasBeenFocused by remember(expanded) { mutableStateOf(false) }
    var isFocused by remember(expanded) { mutableStateOf(false) }
    var isPressed by remember { mutableStateOf(false) }

    LaunchedEffect(expanded, reducedMotion) {
        if (expanded) {
            launch {
                if (!reducedMotion) delay(70L)
                contentAlpha.animateTo(1f, tween(durationMillis = if (reducedMotion) 100 else 150))
            }
            delay(expandDurationMs.toLong())
            runCatching { focusRequester.requestFocus() }
        } else {
            contentAlpha.animateTo(0f, tween(durationMillis = if (reducedMotion) 90 else 110))
        }
    }

    Row(
        modifier = modifier
            .width(pillWidth)
            .height(48.dp)
            .obsidianGlass(
                shape = CircleShape,
                level = ObsidianGlassLevel.Control,
                darkMix = darkMix,
                pressed = isPressed || isFocused,
            )
            .clip(CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    isPressed = true
                    waitForUpOrCancellation()
                    isPressed = false
                }
            }
            .then(
                if (!expanded) {
                    Modifier
                        .semantics {
                            role = Role.Button
                            contentDescription = "Open search"
                        }
                        .clickable { onExpandedChange(true) }
                } else {
                    Modifier
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Leading padding = (48dp - 20dp) / 2 = 14dp so icon is centered when collapsed
        Spacer(modifier = Modifier.width(14.dp))
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = if (expanded) null else "Search",
            tint = if (expanded) activeInk else mutedInk,
            modifier = Modifier.size(20.dp),
        )

        if (expanded || contentAlpha.value > 0.01f) {
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .graphicsLayer { alpha = contentAlpha.value },
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = mutedInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = activeInk,
                    ),
                    cursorBrush = SolidColor(activeInk),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { focusManager.clearFocus() },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { state ->
                            isFocused = state.isFocused
                            if (state.isFocused) {
                                hasBeenFocused = true
                            } else if (hasBeenFocused && expanded && query.isEmpty()) {
                                onExpandedChange(false)
                            }
                        }
                        .onPreviewKeyEvent { keyEvent ->
                            if (keyEvent.key == Key.Escape && keyEvent.type == KeyEventType.KeyUp) {
                                if (query.isNotEmpty()) {
                                    onQueryChange("")
                                } else {
                                    onExpandedChange(false)
                                }
                                true
                            } else {
                                false
                            }
                        },
                )
            }

            IconButton(
                onClick = {
                    if (query.isNotEmpty()) {
                        onQueryChange("")
                    } else {
                        focusManager.clearFocus()
                        onExpandedChange(false)
                    }
                },
                modifier = Modifier
                    .size(48.dp)
                    .graphicsLayer { alpha = contentAlpha.value },
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = if (query.isNotEmpty()) "Clear search" else "Close search",
                    tint = mutedInk,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
