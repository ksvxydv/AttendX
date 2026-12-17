package io.github.ksvxydv.attendx.ui.components.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.attendx.ui.theme.AttendXThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Circular 44dp search button that unrolls horizontally into a pill-shaped search input field.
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
    val extColors = AttendXThemeTokens.colors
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
            .clip(CircleShape)
            .background(extColors.subtleSurface)
            .border(
                border = BorderStroke(
                    width = 1.dp,
                    color = if (expanded) {
                        if (extColors.isDark) extColors.cyanHighlight.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    } else {
                        extColors.border
                    },
                ),
                shape = CircleShape,
            )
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
            tint = if (expanded) MaterialTheme.colorScheme.onSurface else extColors.muted,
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
                        color = extColors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { focusManager.clearFocus() },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { state ->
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
                    tint = extColors.muted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
