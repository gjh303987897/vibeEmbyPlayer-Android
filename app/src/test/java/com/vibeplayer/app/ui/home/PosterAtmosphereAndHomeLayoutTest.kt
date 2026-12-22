package com.vibeplayer.app.ui.home

import androidx.compose.ui.unit.dp
import com.vibeplayer.app.model.MediaItem
import com.vibeplayer.app.ui.details.DetailsUiState
import com.vibeplayer.app.ui.details.pickDefaultEpisodeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PosterAtmosphereAndHomeLayoutTest {

    @Test
    fun sampleFeaturedZonesPreservesIndependentLeftCenterRightHues() {
        val width = 48
        val height = 24
        val pixels = IntArray(width * height) { idx ->
            val x = idx % width
            when {
                x < 16 -> 0xFFCC2222.toInt() // red left
                x < 32 -> 0xFF22CC22.toInt() // green center
                else -> 0xFF2222CC.toInt()   // blue right
            }
        }
        val tones = PosterPaletteSampler.sampleFeaturedZones(pixels, width, height)
        assertNotNull(tones)
        tones!!
        assertTrue("left should stay red-dominant", tones.left.red > tones.left.green && tones.left.red > tones.left.blue)
        assertTrue("center should stay green-dominant", tones.center.green > tones.center.red && tones.center.green > tones.center.blue)
        assertTrue("right should stay blue-dominant", tones.right.blue > tones.right.red && tones.right.blue > tones.right.green)
    }

    @Test
    fun lightThemeLiftRaisesDarkToneToBrightPastel() {
        val darkTone = hsvToColor(210f, 0.50f, 0.20f)
        val lifted = liftForLightTheme(darkTone)
        assertTrue("lifted color should be bright for light theme", lifted.blue > 0.65f)
        assertTrue("lifted color should preserve blue dominance", lifted.blue > lifted.red)
    }

    @Test
    fun transparentBufferReturnsNullPalette() {
        val pixels = IntArray(48 * 24) { 0x00000000 }
        assertNull(PosterPaletteSampler.sampleFeaturedZones(pixels, 48, 24))
    }

    @Test
    fun heroAndRailSizingAdaptForPhoneAndTablet() {
        val phoneHero = computeTrendyHeroHeight(360.dp, 800.dp, hasFeatured = true)
        assertTrue("phone hero stays bounded: $phoneHero", phoneHero in 390.dp..490.dp)

        val emptyHero = computeTrendyHeroHeight(360.dp, 800.dp, hasFeatured = false)
        assertEquals(220.dp, emptyHero)

        val phoneCard = computeRailCardWidth(360.dp, 16.dp)
        assertTrue("phone card leaves next card peeking: $phoneCard", phoneCard in 220.dp..260.dp)

        val tabletCard = computeRailCardWidth(1024.dp, 28.dp)
        assertTrue("tablet card fits multiple whole columns: $tabletCard", tabletCard in 220.dp..310.dp)
    }

    @Test
    fun continueArtworkPrefersBackdropThenPrimaryThenSeries() {
        val withBackdrop = MediaItem(backdropImageUrl = "b", imageUrl = "p", seriesImageUrl = "s")
        val noBackdrop = MediaItem(imageUrl = "p", seriesImageUrl = "s")
        val onlySeries = MediaItem(seriesImageUrl = "s")
        assertEquals("b", continueLandscapeArtworkUrl(withBackdrop))
        assertEquals("p", continueLandscapeArtworkUrl(noBackdrop))
        assertEquals("s", continueLandscapeArtworkUrl(onlySeries))
    }

    @Test
    fun percentWatchedClampsAndExcludesCompletedOrUnstarted() {
        assertNull(percentWatched(MediaItem(playedPercentage = 0.0)))
        assertNull(percentWatched(MediaItem(playedPercentage = 100.0)))
        assertEquals(1, percentWatched(MediaItem(playedPercentage = 0.2)))
        assertEquals(18, percentWatched(MediaItem(playedPercentage = 17.6)))
    }

    @Test
    fun detailsResolvesResumableOrFirstUnwatchedEpisodeForSeries() {
        val ep1 = MediaItem(id = "e1", itemType = "Episode", played = true)
        val ep2 = MediaItem(id = "e2", itemType = "Episode", playbackPositionTicks = 50_000_000L)
        val ep3 = MediaItem(id = "e3", itemType = "Episode", played = false)
        assertEquals("e2", pickDefaultEpisodeId(listOf(ep1, ep2, ep3), preferredId = ""))
        assertEquals("e3", pickDefaultEpisodeId(listOf(ep1, ep3), preferredId = ""))
        assertEquals("e1", pickDefaultEpisodeId(listOf(ep1, ep2, ep3), preferredId = "e1"))

        val seriesState = DetailsUiState(
            item = MediaItem(id = "s1", itemType = "Series"),
            episodes = listOf(ep1, ep2, ep3),
            selectedEpisodeId = "e2"
        )
        assertEquals("e2", seriesState.activePlaybackItem?.id)
    }
}
