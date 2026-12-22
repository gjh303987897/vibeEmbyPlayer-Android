package com.vibeplayer.app.ui.home

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Three-zone color palette sampled from a hero poster or backdrop (left, center, right),
 * mirroring the Qt desktop client's `AppViewModel::featuredColors` + `PosterPalette`.
 */
data class PosterTones(
    val left: Color,
    val center: Color,
    val right: Color
) {
    /** Derives theme-adapted tints: direct in dark mode, lifted pastel HSL in light mode. */
    fun forTheme(darkTheme: Boolean): PosterTones =
        if (darkTheme) this
        else PosterTones(
            left = liftForLightTheme(left),
            center = liftForLightTheme(center),
            right = liftForLightTheme(right)
        )
}

object PosterPaletteSampler {
    private const val SAMPLE_WIDTH = 48
    private const val SAMPLE_HEIGHT = 24
    private const val ZONE_WIDTH = 16
    private const val CACHE_CAPACITY = 24

    private val cache = object : LruCache<String, PosterTones>(CACHE_CAPACITY) {}

    fun cached(url: String): PosterTones? =
        url.takeIf { it.isNotBlank() }?.let { synchronized(cache) { cache.get(it) } }

    fun putCached(url: String, tones: PosterTones) {
        if (url.isBlank()) return
        synchronized(cache) { cache.put(url, tones) }
    }

    /**
     * Extracts 3-zone colors from a Coil-loaded [Drawable]. Must be called off the main thread.
     */
    fun sampleDrawable(url: String, drawable: Drawable?): PosterTones? {
        cached(url)?.let { return it }
        val bitmap = (drawable as? BitmapDrawable)?.bitmap ?: return null
        val sampled = sampleBitmap(bitmap) ?: return null
        putCached(url, sampled)
        return sampled
    }

    /**
     * Scales [bitmap] down to 48×24 (safely copying hardware bitmaps on API 26+)
     * and computes the left/center/right weighted zone tints.
     */
    fun sampleBitmap(bitmap: Bitmap): PosterTones? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        val software = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        } else {
            bitmap
        }
        val scaled = try {
            Bitmap.createScaledBitmap(software, SAMPLE_WIDTH, SAMPLE_HEIGHT, true)
        } catch (_: Throwable) {
            null
        } finally {
            if (software !== bitmap) software.recycle()
        } ?: return null

        return try {
            val pixels = IntArray(SAMPLE_WIDTH * SAMPLE_HEIGHT)
            scaled.getPixels(pixels, 0, SAMPLE_WIDTH, 0, 0, SAMPLE_WIDTH, SAMPLE_HEIGHT)
            sampleFeaturedZones(pixels, SAMPLE_WIDTH, SAMPLE_HEIGHT)
        } finally {
            if (scaled !== software) scaled.recycle()
        }
    }

    /**
     * Pure Kotlin implementation of Qt's `AppViewModel::featuredColors`:
     * averages the left, center, and right thirds independently, weighted by
     * alpha and chromatic range (`0.12 + max(r,g,b) - min(r,g,b)`), then boosts
     * saturation and constrains value so dark or washed-out posters remain atmospheric.
     */
    fun sampleFeaturedZones(pixels: IntArray, width: Int, height: Int): PosterTones? {
        if (width < 3 || height <= 0 || pixels.size < width * height) return null
        val zoneWidth = width / 3
        val zones = ArrayList<Color>(3)
        for (zoneIndex in 0 until 3) {
            val startX = zoneIndex * zoneWidth
            val endX = if (zoneIndex == 2) width else startX + zoneWidth
            var red = 0.0
            var green = 0.0
            var blue = 0.0
            var total = 0.0
            for (y in 0 until height) {
                val rowOffset = y * width
                for (x in startX until endX) {
                    val argb = pixels[rowOffset + x]
                    val a = ((argb ushr 24) and 0xFF) / 255.0
                    val r = ((argb ushr 16) and 0xFF) / 255.0
                    val g = ((argb ushr 8) and 0xFF) / 255.0
                    val b = (argb and 0xFF) / 255.0
                    val low = min(r, min(g, b))
                    val high = max(r, max(g, b))
                    val weight = a * (0.12 + high - low)
                    red += r * weight
                    green += g * weight
                    blue += b * weight
                    total += weight
                }
            }
            if (total <= 0.0) return null
            val avgR = (red / total).toFloat().coerceIn(0f, 1f)
            val avgG = (green / total).toFloat().coerceIn(0f, 1f)
            val avgB = (blue / total).toFloat().coerceIn(0f, 1f)
            val (h, s, v) = rgbToHsv(avgR, avgG, avgB)
            val boostedSat = min(0.82f, s * 1.55f)
            val adjustedVal = (0.52f + v * 0.36f).coerceIn(0f, 1f)
            zones.add(hsvToColor(h, boostedSat, adjustedVal))
        }
        return PosterTones(zones[0], zones[1], zones[2])
    }
}

/**
 * Mirrors Qt's `PosterPalette.posterTint` for light mode: keeps the sampled hue,
 * scales saturation by 1.35x (capped at 0.86), and sets HSL lightness to 0.73.
 */
internal fun liftForLightTheme(tone: Color): Color {
    val (h, s, _) = rgbToHsv(tone.red, tone.green, tone.blue)
    val saturation = min(0.86f, s * 1.35f)
    return hslToColor(h.coerceAtLeast(0f), saturation, 0.73f)
}

/** Tints `#0C0D11` with 13% of the left poster tone, mirroring Qt `PosterAtmosphere.shadowTint`. */
internal fun heroShadowTint(leftTint: Color): Color =
    lerp(Color(0xFF0C0D11), leftTint, 0.13f)

internal fun rgbToHsv(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC
    val h = when {
        delta <= 1e-6f -> 0f
        maxC == r -> 60f * (((g - b) / delta) % 6f)
        maxC == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    val s = if (maxC <= 1e-6f) 0f else delta / maxC
    return Triple(h, s, maxC)
}

internal fun hsvToColor(h: Float, s: Float, v: Float): Color {
    val c = v * s
    val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
    val m = v - c
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f),
        alpha = 1f
    )
}

internal fun hslToColor(h: Float, s: Float, l: Float): Color {
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
    val m = l - c / 2f
    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (r1 + m).coerceIn(0f, 1f),
        green = (g1 + m).coerceIn(0f, 1f),
        blue = (b1 + m).coerceIn(0f, 1f),
        alpha = 1f
    )
}
