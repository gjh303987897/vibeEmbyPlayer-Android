package com.vibeplayer.app.player

data class PlaybackDiagnostics(
    val outputFps: Float? = null,
    val networkBytesPerSecond: Long? = null,
    val cachedDurationMs: Long? = null
)

/** Uses a separate cumulative counter, leaving history accounting untouched. */
class PlaybackDiagnosticSampler {
    private var previousTime: Long? = null
    private var previousBytes: Long? = null

    fun sample(
        nowMs: Long,
        bytes: Long?,
        outputFps: Float?,
        cachedDurationMs: Long? = null
    ): PlaybackDiagnostics {
        val lastTime = previousTime
        val lastBytes = previousBytes
        val speed = if (bytes != null && lastBytes != null && bytes >= lastBytes &&
            lastTime != null && nowMs > lastTime) {
            ((bytes - lastBytes).toDouble() * 1000 / (nowMs - lastTime)).toLong().coerceAtLeast(0)
        } else null
        previousTime = nowMs
        previousBytes = bytes?.takeIf { it >= 0 }
        return PlaybackDiagnostics(
            outputFps = outputFps?.takeIf { it.isFinite() && it >= 0f },
            networkBytesPerSecond = speed,
            cachedDurationMs = cachedDurationMs?.takeIf { it >= 0L }
        )
    }
}

/**
 * Combines IJK's video and audio packet-queue cached durations (in milliseconds) the same way
 * IJK's native buffering watermark (`ff_ffplay.c`) does: when both streams have cached data,
 * report the bottleneck (minimum) so playback stall margin is accurate.
 */
internal fun resolveCachedDurationMs(videoCachedMs: Long, audioCachedMs: Long): Long = when {
    videoCachedMs > 0L && audioCachedMs > 0L -> minOf(videoCachedMs, audioCachedMs)
    videoCachedMs > 0L -> videoCachedMs
    audioCachedMs > 0L -> audioCachedMs
    else -> 0L
}

internal fun formatCachedDuration(durationMs: Long): String {
    val totalSeconds = (durationMs.coerceAtLeast(0L) + 500L) / 1000L
    return if (totalSeconds < 60L) {
        "${totalSeconds}s"
    } else {
        "${totalSeconds / 60L}m ${totalSeconds % 60L}s"
    }
}
