package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.colorFabActive
import com.v2ray.ang.ui.mobile.compose.colorFabInactiveDark
import com.v2ray.ang.ui.mobile.compose.colorFabInactiveLight
import com.v2ray.ang.ui.mobile.compose.colorFabTesting
import com.v2ray.ang.ui.mobile.main.MainAction
import kotlinx.coroutines.launch

private val TRACK_MIN_HEIGHT = 44.dp
private val BAR_MAX_WIDTH = 480.dp
private const val TEXT_MAX_SP = 14f
private const val TEXT_MIN_SP = 10f
private const val TEXT_LINE_HEIGHT_FACTOR = 1.3f

// === V2Plus: big animated connect button ===
val V2PlusConnectFabSize = 96.dp
// The FAB center sits this fraction of the screen height up from the bottom edge,
// i.e. at the top boundary of the lower-30% zone of the display.
const val V2PLUS_CONNECT_FAB_BOTTOM_FRACTION = 0.30f
private const val CONNECT_ICON_SIZE_DP = 40
private const val CONNECT_PULSE_DURATION_MS = 1600
private const val CONNECT_BREATHING_DURATION_MS = 900

/**
 * Connection status bar: a rounded track with the status message.
 *
 * === V2Plus ===: the small connect knob was moved out of the track into [V2PlusConnectFab]
 * (a big, animated, centered button floating above the bar). The track keeps the status
 * message; tapping it still tests the current server. On wide screens the bar is capped
 * at [BAR_MAX_WIDTH] and centered.
 */
@Composable
fun MainBottomBar(
    displayText: String,
    isRunning: Boolean,
    isDarkTheme: Boolean,
    onAction: (MainAction) -> Unit,
    modifier: Modifier = Modifier,
    // === V2Plus: smart-matching (testing) state (the indicator itself lives in the FAB) ===
    isTesting: Boolean = false
) {
    // The track is tall enough for two lines of text at the largest size (at the current font scale), so
    // its height is the same whether the message takes one line or two, in every language.
    val twoLinesHeight = with(LocalDensity.current) {
        (TEXT_MAX_SP * TEXT_LINE_HEIGHT_FACTOR * 2).sp.toDp()
    }
    val trackHeight = maxOf(TRACK_MIN_HEIGHT, twoLinesHeight + 20.dp)

    Box(
        modifier = modifier
            // On wide screens (tablets, landscape) the bar keeps a phone-like width and stays centered
            // instead of stretching across the whole screen.
            .widthIn(max = BAR_MAX_WIDTH)
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .shadow(elevation = 3.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClick = { onAction(MainAction.TestCurrentServer) })
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            // At most two lines of a fixed line height, shrinking the font if needed, so a longer
            // message (for example a ping result in Persian) never makes the bar taller.
            var fontSizeSp by remember(displayText) { mutableFloatStateOf(TEXT_MAX_SP) }
            Text(
                text = displayText,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = fontSizeSp.sp,
                    lineHeight = (fontSizeSp * TEXT_LINE_HEIGHT_FACTOR).sp,
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.None
                    )
                ),
                textAlign = TextAlign.Start,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { contentDescription = displayText }
            )
        }
    }
}

/**
 * === V2Plus: the main connect button ===
 *
 * A large round FAB, horizontally centered on screen, floating in the lower-30% zone of the
 * display (its center sits [V2PLUS_CONNECT_FAB_BOTTOM_FRACTION] of the screen height above the
 * bottom edge — [MainScreen] computes the exact offset). It carries the connection animation:
 *
 * - the icon spins continuously while smart matching ([isTesting]) runs and performs a spin
 *   when the user taps to connect;
 * - while connected ([isRunning]) or matching, the button gently breathes and two halo rings
 *   expand and fade around it.
 */
@Composable
fun V2PlusConnectFab(
    isRunning: Boolean,
    isDarkTheme: Boolean,
    isTesting: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val rotationAnim = remember { Animatable(0f) }

    // Spin continuously while smart matching runs.
    LaunchedEffect(isTesting) {
        if (isTesting) {
            rotationAnim.snapTo(0f)
            while (true) {
                rotationAnim.animateTo(360f, tween(1000, easing = LinearEasing))
                rotationAnim.snapTo(0f)
            }
        } else {
            rotationAnim.snapTo(0f)
        }
    }

    LaunchedEffect(isRunning) {
        if (!isRunning && !isTesting) {
            rotationAnim.snapTo(0f)
        }
    }

    // Breathing pulse: only runs while connected or matching; idle button stays static.
    val breathing = remember { Animatable(1f) }
    LaunchedEffect(isRunning, isTesting) {
        if (isRunning || isTesting) {
            while (true) {
                breathing.animateTo(
                    1.06f,
                    tween(CONNECT_BREATHING_DURATION_MS, easing = FastOutSlowInEasing)
                )
                breathing.animateTo(
                    1f,
                    tween(CONNECT_BREATHING_DURATION_MS, easing = FastOutSlowInEasing)
                )
            }
        } else {
            breathing.snapTo(1f)
        }
    }

    // Expanding halo rings: a 0..1 progress loop; a second ring derives a half-cycle offset.
    val halo = remember { Animatable(0f) }
    LaunchedEffect(isRunning, isTesting) {
        if (isRunning || isTesting) {
            while (true) {
                halo.animateTo(
                    1f,
                    tween(CONNECT_PULSE_DURATION_MS, easing = LinearOutSlowInEasing)
                )
                halo.snapTo(0f)
            }
        } else {
            halo.snapTo(0f)
        }
    }

    val containerColor = when {
        isTesting -> colorFabTesting
        isRunning -> colorFabActive
        else -> if (isDarkTheme) colorFabInactiveDark else colorFabInactiveLight
    }
    val animated = isRunning || isTesting

    // Extra room so the expanding halo rings are never clipped.
    Box(
        modifier = modifier.size(V2PlusConnectFabSize * 2),
        contentAlignment = Alignment.Center
    ) {
        if (animated) {
            ConnectHaloRing(
                progress = halo.value,
                color = containerColor,
                strokeWidth = 3.dp
            )
            // Second ring runs half a cycle behind (wraps continuously at the loop point).
            ConnectHaloRing(
                progress = (halo.value + 0.5f) % 1f,
                color = containerColor,
                strokeWidth = 2.dp
            )
        }
        FloatingActionButton(
            onClick = {
                if (!isRunning && !isTesting) {
                    scope.launch {
                        rotationAnim.animateTo(720f, tween(3000, easing = LinearEasing))
                    }
                }
                onToggle()
            },
            modifier = Modifier
                .size(V2PlusConnectFabSize)
                .graphicsLayer {
                    scaleX = breathing.value
                    scaleY = breathing.value
                },
            shape = CircleShape,
            // === V2Plus: green when connected, amber while smart matching ===
            containerColor = containerColor
        ) {
            Icon(
                painter = when {
                    // === V2Plus: sync icon while smart matching ===
                    isTesting -> painterResource(R.drawable.ic_sync_24dp)
                    isRunning -> painterResource(R.drawable.ic_stop_24dp)
                    else -> painterResource(R.drawable.ic_play_24dp)
                },
                contentDescription = stringResource(
                    if (isRunning) R.string.acc_stop else R.string.acc_start
                ),
                tint = Color.White,
                modifier = Modifier
                    .size(CONNECT_ICON_SIZE_DP.dp)
                    .graphicsLayer { rotationZ = rotationAnim.value }
            )
        }
    }
}

/** One expanding, fading ring of the connection animation; [progress] runs from 0 to 1. */
@Composable
private fun ConnectHaloRing(
    progress: Float,
    color: Color,
    strokeWidth: Dp
) {
    Box(
        modifier = Modifier
            .size(V2PlusConnectFabSize)
            .graphicsLayer {
                scaleX = 1f + progress * 0.9f
                scaleY = 1f + progress * 0.9f
                alpha = (1f - progress) * 0.45f
            }
            .border(width = strokeWidth, color = color, shape = CircleShape)
    )
}
