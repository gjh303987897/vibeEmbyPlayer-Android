package com.vibeplayer.app.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.os.SystemClock
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import com.vibeplayer.app.player.normalizeVideoZoom

/** Playback speed used while the video surface is held down. */
const val PLAYER_GESTURE_SPEED = 2f

/** Move the held-speed badge after two seconds measured from finger down. */
private const val SPEED_INDICATOR_DOCK_DELAY_MS = 2_000L

/** What the video-surface gesture layer recognised. */
enum class PlayerGestureKind { Brightness, Volume, Speed, Seek, Zoom }

/**
 * Current gesture feedback: null while idle. Rendered by [PlayerGestureOverlay];
 * the gesture modifier itself must not draw, or publishing a new value would
 * restart the pointer loop in the middle of the gesture.
 */
class PlayerGestureState {
    var indicator: PlayerGestureIndicator? by mutableStateOf(null)
        private set

    internal fun show(kind: PlayerGestureKind, value: Float) {
        indicator = PlayerGestureIndicator(kind, value)
    }

    internal fun showSpeed(value: Float, docked: Boolean) {
        indicator = PlayerGestureIndicator(PlayerGestureKind.Speed, value, speedDocked = docked)
    }

    internal fun showSeek(startPositionMs: Long, targetPositionMs: Long, durationMs: Long) {
        indicator = PlayerGestureIndicator(
            kind = PlayerGestureKind.Seek,
            value = targetPositionMs.toFloat() / durationMs,
            seekPositionMs = targetPositionMs,
            seekDeltaMs = targetPositionMs - startPositionMs
        )
    }

    internal fun hide() {
        indicator = null
    }
}

data class PlayerGestureIndicator(
    val kind: PlayerGestureKind,
    /** 0..1 for brightness / volume, the effective speed for a long press. */
    val value: Float,
    val seekPositionMs: Long? = null,
    val seekDeltaMs: Long? = null,
    val speedDocked: Boolean = false
) {
    val icon: ImageVector
        get() = when (kind) {
            PlayerGestureKind.Brightness -> Icons.Outlined.Brightness6
            PlayerGestureKind.Volume -> Icons.AutoMirrored.Outlined.VolumeUp
            PlayerGestureKind.Speed -> Icons.Outlined.FastForward
            PlayerGestureKind.Zoom -> Icons.Outlined.ZoomIn
            PlayerGestureKind.Seek -> if ((seekDeltaMs ?: 0L) < 0L) {
                Icons.Outlined.FastRewind
            } else {
                Icons.Outlined.FastForward
            }
        }

    /** Brightness, volume and seeking get a bar; speed shows its multiplier. */
    val progress: Float?
        get() = if (kind == PlayerGestureKind.Speed || kind == PlayerGestureKind.Zoom) null else value

    val valueLabel: String
        get() = when (kind) {
            PlayerGestureKind.Speed -> {
                val digits = if (value % 1f == 0f) value.toInt().toString() else value.toString()
                "${digits}x"
            }
            PlayerGestureKind.Seek -> {
                val delta = seekDeltaMs ?: 0L
                val sign = if (delta < 0L) "−" else "+"
                "$sign${formatGestureTime(abs(delta))}  ·  ${formatGestureTime(seekPositionMs ?: 0L)}"
            }
            else -> "${(value * 100).roundToInt()}%"
        }
}

private fun formatGestureTime(positionMs: Long): String {
    val seconds = positionMs / 1_000L
    val minutes = seconds / 60L
    return if (minutes >= 60L) {
        "%d:%02d:%02d".format(minutes / 60L, minutes % 60L, seconds % 60L)
    } else {
        "%d:%02d".format(minutes, seconds % 60L)
    }
}

@Composable
fun rememberPlayerGestureState(): PlayerGestureState = remember { PlayerGestureState() }

/**
 * The gestures a viewer expects over the video:
 *
 * - single tap toggles the control overlay (tapping again brings it back);
 * - double tap anywhere pauses / resumes;
 * - long press plays at [speedWhilePressed] until released;
 * - horizontal drag previews a relative seek, committed once on release;
 * - vertical drag on the left half sets screen brightness, on the right half the
 *   player volume.
 *
 * Apply it to a transparent layer that sits *under* the control overlays: Compose
 * delivers pointer events to the topmost hit node first, and this loop gives up as
 * soon as a change is consumed, so the buttons, the scrubber and the top bar keep
 * the touches they need. A gesture is only claimed once it is unambiguous - past the
 * touch slop, or past the long-press timeout - which is why a single tap is reported
 * one double-tap window late: until then a tap and the first half of a double tap
 * cannot be told apart.
 *
 * Brightness is applied to this app's window (the only mechanism available to a
 * third-party app) and handed back to the system when the player goes away, so no
 * other screen is left dimmed.
 */
@Composable
fun Modifier.playerGestureSurface(
    gesture: PlayerGestureState,
    onToggleControls: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onLongPressSpeedStart: (Float) -> Unit,
    onLongPressSpeedEnd: () -> Unit,
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    speedWhilePressed: Float = PLAYER_GESTURE_SPEED,
    enabled: Boolean = true,
    zoomScale: Float = 1f,
    onZoomChange: (Float) -> Unit = {},
    onReadVolume: (() -> Float)? = null
): Modifier {
    val context = LocalContext.current
    val view = LocalView.current
    val brightness = remember(context) { PlayerBrightnessController(context) }
    // The pointer loop outlives recomposition, so it has to call the latest lambdas.
    val currentToggleControls by rememberUpdatedState(onToggleControls)
    val currentTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
    val currentSpeedStart by rememberUpdatedState(onLongPressSpeedStart)
    val currentSpeedEnd by rememberUpdatedState(onLongPressSpeedEnd)
    val currentSpeedWhilePressed by rememberUpdatedState(speedWhilePressed)
    val currentVolumeChange by rememberUpdatedState(onVolumeChange)
    val currentVolume by rememberUpdatedState(volume)
    val currentReadVolume by rememberUpdatedState(onReadVolume)
    val currentPositionMs by rememberUpdatedState(positionMs)
    val currentDurationMs by rememberUpdatedState(durationMs)
    val currentSeek by rememberUpdatedState(onSeek)
    val currentZoom by rememberUpdatedState(zoomScale)
    val currentZoomChange by rememberUpdatedState(onZoomChange)
    DisposableEffect(brightness) {
        // Leaving the player mid-gesture must not leave the window dimmed, and a
        // long press that was still held when the screen went away must not leave
        // playback sped up (the pointer loop is cancelled before it can undo it).
        onDispose {
            brightness.restore()
            currentSpeedEnd()
            gesture.hide()
        }
    }

    return this.pointerInput(enabled) {
        if (!enabled) return@pointerInput
        // ViewConfiguration.touchSlop is already reported in pixels.
        val slopPx = viewConfiguration.touchSlop
        try {
            awaitEachGesture {
                // Final pass = observe the event after every other node did, so a
                // control that claimed the touch makes this loop give up instead of
                // acting on the same touch a second time.
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                if (down.isConsumed) {
                    // The press already belongs to a control; don't run a gesture that
                    // would only fire its long-press timeout while a button is held.
                    return@awaitEachGesture
                }
                val pointerId: PointerId = down.id
                var axis: PlayerGestureKind? = null
                var speedBoosted = false
                var speedIndicatorDocked = false
                var dragOrigin: Offset? = null
                var dragInitialValue = 0f
                var seekStartPositionMs = 0L
                var seekDurationMs = 0L
                var seekTargetMs = 0L
                var done = false
                var zooming = false
                var gestureZoom = currentZoom
                while (!done) {
                    // Both deadlines are measured from the original press. A still
                    // finger sends no events, so each timeout must wake this loop.
                    // The floor also keeps either deadline alive after a slow frame.
                    val elapsedMs = SystemClock.uptimeMillis() - down.uptimeMillis
                    val timeoutMs = when {
                        zooming -> null
                        axis == null && !speedBoosted -> viewConfiguration.longPressTimeoutMillis - elapsedMs
                        speedBoosted && !speedIndicatorDocked -> SPEED_INDICATOR_DOCK_DELAY_MS - elapsedMs
                        else -> null
                    }
                    val event = if (timeoutMs != null) {
                        withTimeoutOrNull(timeoutMs.coerceAtLeast(1L)) {
                            awaitPointerEvent(PointerEventPass.Final)
                        }
                    } else awaitPointerEvent(PointerEventPass.Final)
                    if (event == null) {
                        if (!speedBoosted) {
                            // Timeout with no decisive movement: long press.
                            speedBoosted = true
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            currentSpeedStart(currentSpeedWhilePressed)
                            gesture.showSpeed(currentSpeedWhilePressed, docked = false)
                        } else {
                            // A continued hold moves only the readout, not playback speed.
                            speedIndicatorDocked = true
                            gesture.showSpeed(currentSpeedWhilePressed, docked = true)
                        }
                        continue
                    }
                    if (zooming || event.changes.count { it.pressed } >= 2) {
                        // Once two fingers arrive, never turn their release into a tap or seek.
                        if (event.changes.any { it.isConsumed }) break
                        if (speedBoosted) { currentSpeedEnd(); speedBoosted = false }
                        zooming = true
                        axis = null
                        if (event.changes.count { it.pressed && it.previousPressed } >= 2) {
                            gestureZoom = normalizeVideoZoom(gestureZoom * event.calculateZoom())
                            currentZoomChange(gestureZoom)
                            gesture.show(PlayerGestureKind.Zoom, gestureZoom)
                        }
                        event.changes.forEach { it.consume() }
                        done = event.changes.none { it.pressed }
                        continue
                    }
                    val change = event.changes.firstOrNull { it.id == pointerId }
                    if (change == null || change.isConsumed) {
                        // A control took this touch, or the finger left the surface.
                        done = true
                        continue
                    }
                    when {
                        !change.pressed -> {
                            if (axis == PlayerGestureKind.Seek) {
                                seekTargetMs = swipeSeekTarget(
                                    startPositionMs = seekStartPositionMs,
                                    durationMs = seekDurationMs,
                                    dragDistancePx = change.position.x - down.position.x,
                                    surfaceWidthPx = size.width.toFloat()
                                )
                                if (currentDurationMs > 0L && seekTargetMs != seekStartPositionMs) {
                                    currentSeek(seekTargetMs)
                                }
                            } else if (axis == null && !speedBoosted) {
                                // Lifted without becoming a drag or a long press: a tap,
                                // or the first tap of a double tap.
                                if (awaitSecondTap(pointerId) != null) {
                                    currentTogglePlayPause()
                                    // Swallow the rest of the second tap, otherwise its
                                    // release would read as one more tap.
                                    awaitAllPointersUp()
                                } else {
                                    currentToggleControls()
                                }
                            }
                            done = true
                        }

                        axis == PlayerGestureKind.Seek -> {
                            seekTargetMs = swipeSeekTarget(
                                startPositionMs = seekStartPositionMs,
                                durationMs = seekDurationMs,
                                dragDistancePx = change.position.x - down.position.x,
                                surfaceWidthPx = size.width.toFloat()
                            )
                            gesture.showSeek(seekStartPositionMs, seekTargetMs, seekDurationMs)
                        }

                        axis != null -> applyGestureDrag(
                            axis = axis,
                            position = change.position,
                            origin = dragOrigin ?: down.position,
                            initialValue = dragInitialValue,
                            surfaceHeightPx = size.height.toFloat(),
                            brightness = brightness,
                            gesture = gesture,
                            onVolumeChange = currentVolumeChange
                        )

                        speedBoosted -> Unit // a long press runs until the finger lifts

                        else -> {
                            val delta = change.position - down.position
                            if (abs(delta.x) >= slopPx && abs(delta.x) >= abs(delta.y)) {
                                // Unknown-duration streams have no bounded target to seek to.
                                if (currentDurationMs <= 0L) {
                                    done = true
                                    continue
                                }
                                axis = PlayerGestureKind.Seek
                                seekDurationMs = currentDurationMs
                                seekStartPositionMs = currentPositionMs.coerceIn(0L, seekDurationMs)
                                seekTargetMs = swipeSeekTarget(
                                    startPositionMs = seekStartPositionMs,
                                    durationMs = seekDurationMs,
                                    dragDistancePx = delta.x,
                                    surfaceWidthPx = size.width.toFloat()
                                )
                                gesture.showSeek(seekStartPositionMs, seekTargetMs, seekDurationMs)
                                continue
                            }
                            if (abs(delta.y) >= slopPx && abs(delta.y) > abs(delta.x)) {
                                // Left half = brightness (when a window is reachable),
                                // right half = the player volume. Anchor on the initial
                                // touchdown side so slight drift does not cross halves.
                                axis = if (down.position.x < size.width / 2f &&
                                    brightness.canControl
                                ) {
                                    PlayerGestureKind.Brightness
                                } else {
                                    PlayerGestureKind.Volume
                                }
                                dragOrigin = change.position
                                dragInitialValue = if (axis == PlayerGestureKind.Brightness) {
                                    brightness.currentValue
                                } else {
                                    (currentReadVolume?.invoke() ?: currentVolume).coerceIn(0f, 1f)
                                }
                                // Show the captured baseline without pushing an immediate write;
                                // actual adjustments begin as soon as the finger moves further.
                                gesture.show(axis, dragInitialValue)
                            }
                            // Small movements stay undecided until an axis wins.
                        }
                    }
                }
                if (speedBoosted) currentSpeedEnd()
                gesture.hide()
            }
        } finally {
            currentSpeedEnd()
            gesture.hide()
        }
    }
}

private fun applyGestureDrag(
    axis: PlayerGestureKind,
    position: Offset,
    origin: Offset,
    initialValue: Float,
    surfaceHeightPx: Float,
    brightness: PlayerBrightnessController,
    gesture: PlayerGestureState,
    onVolumeChange: (Float) -> Unit
) {
    // Map relative movement onto the value captured when the drag started.
    val fraction = verticalGestureFraction(
        initialValue = initialValue,
        originY = origin.y,
        positionY = position.y,
        surfaceHeightPx = surfaceHeightPx
    )
    when (axis) {
        PlayerGestureKind.Brightness -> {
            brightness.setBrightness(fraction)
            gesture.show(axis, fraction)
        }
        PlayerGestureKind.Volume -> {
            onVolumeChange(fraction)
            gesture.show(axis, fraction)
        }
        PlayerGestureKind.Speed -> Unit
        PlayerGestureKind.Seek -> Unit
        PlayerGestureKind.Zoom -> Unit
    }
}

/**
 * Relative vertical gesture calculation: swiping across 65% of the video height
 * sweeps the full 0..1 range, and invalid surface dimensions preserve the baseline
 * instead of jumping to 0% or 100%.
 */
internal fun verticalGestureFraction(
    initialValue: Float,
    originY: Float,
    positionY: Float,
    surfaceHeightPx: Float
): Float {
    val safeInitial = if (initialValue.isFinite()) initialValue.coerceIn(0f, 1f) else 0.5f
    if (!surfaceHeightPx.isFinite() || surfaceHeightPx <= 0f ||
        !originY.isFinite() || !positionY.isFinite()
    ) {
        return safeInitial
    }
    val travelPx = (surfaceHeightPx * VERTICAL_GESTURE_TRAVEL_RATIO).coerceAtLeast(1f)
    return (safeInitial + (originY - positionY) / travelPx).coerceIn(0f, 1f)
}

private const val VERTICAL_GESTURE_TRAVEL_RATIO = 0.65f

/** A full-width swipe spans 10% of the video, bounded to 30 seconds..5 minutes. */
internal fun swipeSeekTarget(
    startPositionMs: Long,
    durationMs: Long,
    dragDistancePx: Float,
    surfaceWidthPx: Float
): Long {
    if (durationMs <= 0L || surfaceWidthPx <= 0f) return startPositionMs
    val rangeMs = (durationMs / 10L).coerceIn(30_000L, 300_000L)
    val deltaMs = (dragDistancePx.toDouble() / surfaceWidthPx * rangeMs).roundToLong()
    return (startPositionMs.coerceIn(0L, durationMs) + deltaMs).coerceIn(0L, durationMs)
}

/**
 * Waits for a second finger inside the double-tap window and returns its change, or
 * null when the window closed first (so the first tap really was a single tap).
 */
private suspend fun AwaitPointerEventScope.awaitSecondTap(firstPointerId: PointerId): PointerInputChange? =
    withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) {
        var second: PointerInputChange? = null
        while (second == null) {
            val event = awaitPointerEvent(PointerEventPass.Final)
            // The first finger lifting again must not end the wait: only a *new*
            // pointer going down means a double tap.
            second = event.changes.firstOrNull { it.id != firstPointerId && it.pressed && !it.isConsumed }
        }
        second
    }

/** Drains events until every finger left the surface (used after a double tap). */
private suspend fun AwaitPointerEventScope.awaitAllPointersUp() {
    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis * 4) {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Final)
            if (event.changes.none { it.pressed }) return@withTimeoutOrNull
        }
    }
}

/**
 * Readout for the gesture in progress. A held speed indicator moves from the
 * center to the lower-right corner. The player screens draw this separately from
 * [playerGestureSurface], so updates cannot restart the pointer loop.
 */
@Composable
fun PlayerGestureOverlay(
    indicator: PlayerGestureIndicator?,
    modifier: Modifier = Modifier
) {
    if (indicator == null) return
    val docked = indicator.kind == PlayerGestureKind.Speed && indicator.speedDocked
    val cornerBias by animateFloatAsState(
        targetValue = if (docked) 1f else 0f,
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "Speed indicator position"
    )
    Box(
        modifier = modifier
            .padding(horizontal = 24.dp, vertical = 72.dp),
        contentAlignment = BiasAbsoluteAlignment(cornerBias, cornerBias)
    ) {
        Box(
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                .padding(horizontal = 18.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = indicator.icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
                Text(
                    text = indicator.valueLabel,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center
                )
                indicator.progress?.let { progress ->
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .width(120.dp)
                            .padding(top = 2.dp),
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.3f)
                    )
                }
            }
        }
    }
}

/**
 * Applies brightness on top of the system slider through the window attribute - the
 * only route available without the WRITE_SETTINGS system permission. Restoring writes
 * BRIGHTNESS_OVERRIDE_NONE, which hands control back to the system value.
 */
internal class PlayerBrightnessController(context: Context) {

    private val window = context.findActivity()?.window

    /** False when no window is reachable (preview / non-activity context). */
    val canControl: Boolean get() = window != null

    private var overridden = false

    val currentValue: Float
        get() {
            val win = window ?: return DEFAULT_BRIGHTNESS_FRACTION
            val currentOverride = win.attributes?.screenBrightness ?: BRIGHTNESS_OVERRIDE_NONE
            if (currentOverride in 0f..MAX_BRIGHTNESS) {
                return windowBrightnessToFraction(currentOverride)
            }
            val resolver = win.context?.contentResolver
            val floatSetting = resolver?.let { cr ->
                runCatching { Settings.System.getFloat(cr, "screen_brightness_float") }.getOrNull()
            }
            val intSetting = resolver?.let { cr ->
                runCatching { Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS) }.getOrNull()
            }
            val configMax = runCatching {
                val res = Resources.getSystem()
                val id = res.getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android")
                if (id != 0) res.getInteger(id) else null
            }.getOrNull()
            return normalizeSystemBrightness(floatSetting, intSetting, configMax)
        }

    fun setBrightness(fraction: Float) {
        val attributes = window?.attributes ?: return
        attributes.screenBrightness = fractionToWindowBrightness(fraction)
        window.attributes = attributes
        overridden = true
    }

    fun restore() {
        if (!overridden) return
        val attributes = window?.attributes ?: return
        attributes.screenBrightness = BRIGHTNESS_OVERRIDE_NONE
        window.attributes = attributes
        overridden = false
    }

    companion object {
        const val BRIGHTNESS_OVERRIDE_NONE = -1.0f
        const val MIN_BRIGHTNESS = 0.08f
        const val MAX_BRIGHTNESS = 1.0f
        const val DEFAULT_BRIGHTNESS_FRACTION = 0.5f
    }
}

/**
 * Normalizes Android system brightness across AOSP and OEM extended backlight scales
 * (e.g. Xiaomi/OPPO/vivo 0..2047 or 0..4095, Huawei 0..10000, Android 11+ float 0..1)
 * so the initial gesture baseline never overflows > 1.0f.
 */
internal fun normalizeSystemBrightness(
    floatSetting: Float?,
    intSetting: Int?,
    configMax: Int?
): Float {
    if (floatSetting != null && floatSetting.isFinite() && floatSetting in 0f..1f) {
        return floatSetting
    }
    if (intSetting != null && intSetting >= 0) {
        val baseMax = configMax?.takeIf { it > 0 } ?: 255
        val scaleMax = if (intSetting <= baseMax) {
            baseMax
        } else {
            OEM_BRIGHTNESS_CEILINGS.firstOrNull { intSetting <= it } ?: intSetting
        }
        return (intSetting.toFloat() / scaleMax.toFloat()).coerceIn(0f, 1f)
    }
    return PlayerBrightnessController.DEFAULT_BRIGHTNESS_FRACTION
}

internal fun fractionToWindowBrightness(fraction: Float): Float {
    val clamped = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else PlayerBrightnessController.DEFAULT_BRIGHTNESS_FRACTION
    val span = PlayerBrightnessController.MAX_BRIGHTNESS - PlayerBrightnessController.MIN_BRIGHTNESS
    return (PlayerBrightnessController.MIN_BRIGHTNESS + clamped * span)
        .coerceIn(PlayerBrightnessController.MIN_BRIGHTNESS, PlayerBrightnessController.MAX_BRIGHTNESS)
}

internal fun windowBrightnessToFraction(windowBrightness: Float): Float {
    if (!windowBrightness.isFinite()) return PlayerBrightnessController.DEFAULT_BRIGHTNESS_FRACTION
    val span = PlayerBrightnessController.MAX_BRIGHTNESS - PlayerBrightnessController.MIN_BRIGHTNESS
    return ((windowBrightness - PlayerBrightnessController.MIN_BRIGHTNESS) / span).coerceIn(0f, 1f)
}

private val OEM_BRIGHTNESS_CEILINGS = intArrayOf(255, 1023, 2047, 4095, 8191, 10000, 16383, 65535)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
