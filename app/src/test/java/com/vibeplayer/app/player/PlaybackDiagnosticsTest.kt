package com.vibeplayer.app.player

import org.junit.Assert.*
import org.junit.Test

class PlaybackDiagnosticsTest {
    @Test fun usesElapsedTimeAndDoesNotReportSourceFps() {
        val sampler = PlaybackDiagnosticSampler()
        assertNull(sampler.sample(1000, 4000, 23.5f).networkBytesPerSecond)
        val next = sampler.sample(2500, 10_000, 14f)
        assertEquals(4000L, next.networkBytesPerSecond)
        assertEquals(14f, next.outputFps)
        assertEquals(0L, sampler.sample(3500, 10_000, 0f).networkBytesPerSecond)
    }

    @Test fun localPlaybackAndResetCountersDoNotProduceFalseRates() {
        val sampler = PlaybackDiagnosticSampler()
        assertNull(sampler.sample(1000, null, Float.NaN).networkBytesPerSecond)
        assertNull(sampler.sample(2000, null, Float.POSITIVE_INFINITY).outputFps)
        assertNull(sampler.sample(3000, 1000, -1f).networkBytesPerSecond)
        assertNull(sampler.sample(4000, 50, 24f).networkBytesPerSecond)
        assertEquals(50L, sampler.sample(5000, 100, 24f).networkBytesPerSecond)
        assertNull(sampler.sample(5000, 150, 24f).networkBytesPerSecond)
    }

    @Test fun resolvesAndFormatsCachedDuration() {
        val sampler = PlaybackDiagnosticSampler()
        assertEquals(8_400L, sampler.sample(1000, null, null, 8_400L).cachedDurationMs)
        assertNull(sampler.sample(2000, null, null, -5L).cachedDurationMs)
        assertNull(sampler.sample(3000, null, null, null).cachedDurationMs)

        assertEquals(3_200L, resolveCachedDurationMs(videoCachedMs = 3_200L, audioCachedMs = 5_000L))
        assertEquals(4_000L, resolveCachedDurationMs(videoCachedMs = 4_000L, audioCachedMs = 0L))
        assertEquals(2_500L, resolveCachedDurationMs(videoCachedMs = 0L, audioCachedMs = 2_500L))
        assertEquals(0L, resolveCachedDurationMs(videoCachedMs = 0L, audioCachedMs = 0L))

        assertEquals("0s", formatCachedDuration(0L))
        assertEquals("13s", formatCachedDuration(12_800L))
        assertEquals("1m 0s", formatCachedDuration(59_600L))
        assertEquals("1m 15s", formatCachedDuration(75_200L))
        assertEquals("2m 0s", formatCachedDuration(119_600L))
    }
}
