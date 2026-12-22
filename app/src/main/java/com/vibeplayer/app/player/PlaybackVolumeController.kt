package com.vibeplayer.app.player

import android.content.Context
import android.media.AudioManager
import android.os.Build
import kotlin.math.roundToInt

/** One volume scale for surface gestures, the slider and the device media keys. */
internal class PlaybackVolumeController(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)

    private val minStep: Int
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { audio?.getStreamMinVolume(AudioManager.STREAM_MUSIC) ?: 0 }.getOrDefault(0)
        } else 0

    private val maxStep: Int
        get() = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0

    val volume: Float
        get() {
            val manager = audio ?: return 1f
            val current = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
            return volumeStepToFraction(current, minStep, maxStep)
        }

    fun setVolume(fraction: Float): Float {
        val manager = audio ?: return 1f
        if (!fraction.isFinite() || manager.isVolumeFixed) return volume
        val min = minStep
        val max = maxStep
        val targetStep = volumeFractionToStep(fraction, min, max)
        val currentStep = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (targetStep != currentStep) {
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
        }
        return volumeStepToFraction(manager.getStreamVolume(AudioManager.STREAM_MUSIC), min, max)
    }
}

internal fun volumeStepToFraction(step: Int, minStep: Int, maxStep: Int): Float {
    val span = (maxStep - minStep).coerceAtLeast(1)
    return ((step - minStep).toFloat() / span).coerceIn(0f, 1f)
}

internal fun volumeFractionToStep(fraction: Float, minStep: Int, maxStep: Int): Int {
    val clampedMax = maxStep.coerceAtLeast(minStep)
    val span = clampedMax - minStep
    if (span <= 0) return minStep
    return (minStep + (fraction.coerceIn(0f, 1f) * span).roundToInt()).coerceIn(minStep, clampedMax)
}
