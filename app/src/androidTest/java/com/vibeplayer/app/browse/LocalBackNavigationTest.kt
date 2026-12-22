package com.vibeplayer.app.browse

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.setContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vibeplayer.app.MainActivity
import com.vibeplayer.app.data.local.db.entity.LocalMediaRootEntity
import com.vibeplayer.app.ui.local.LocalBrowseScreen
import com.vibeplayer.app.ui.local.LocalBrowseViewModel
import com.vibeplayer.app.ui.local.LocalPlayerScreen
import com.vibeplayer.app.ui.navigation.Routes
import java.io.FileInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real browse/player screens and NavHost lifecycle; synthetic metadata, no media playback. */
@RunWith(AndroidJUnit4::class)
class LocalBackNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private lateinit var nav: NavHostController
    private lateinit var browse: LocalBrowseViewModel

    @Test fun systemAndToolbarBackWalkFoldersThenRootsBeforeLeaving() {
        openFixture()
        enterFolder("FolderA", 2)
        enterFolder("FolderZ", 3)

        pressBack()
        assertDirectory("FolderA", 2)
        compose.onNodeWithContentDescription("Go back").performClick()
        assertDirectory("Back navigation fixture", 1)

        pressBack()
        compose.waitUntil { !browse.uiState.value.browsingDirectory }
        compose.runOnIdle {
            assertEquals(Routes.LOCAL_HOME, nav.currentDestination?.route)
            assertFalse(browse.uiState.value.loading)
            assertNull(browse.uiState.value.error)
        }
        pressBack()
        compose.onNodeWithText("Fixture services").assertIsDisplayed()
    }

    @Test fun systemBackFromPlayerKeepsTheDirectoryAndItsBackStack() {
        openFixture()
        enterFolder("FolderA", 2)
        enterFolder("FolderZ", 3)
        val originalStack = browse.uiState.value.stack

        // The test provider has metadata only. The production player opens its
        // normal failure UI without decoding or sending audio to any device.
        compose.onNodeWithText("Alpha.mkv").performScrollTo().performClick()
        compose.waitUntil { nav.currentDestination?.route == Routes.LOCAL_PLAYER }
        pressBack()

        assertDirectory("FolderZ", 3)
        compose.runOnIdle { assertEquals(originalStack, browse.uiState.value.stack) }
        pressBack()
        assertDirectory("FolderA", 2)
        pressBack()
        assertDirectory("Back navigation fixture", 1)
    }

    private fun openFixture() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val fixture = Uri.parse("content://${instrumentation.context.packageName}.sort-fixture")
        // Warm this test-only provider on OEMs that block cold background starts.
        instrumentation.uiAutomation.executeShellCommand("content call --uri $fixture --method count").use {
            FileInputStream(it.fileDescriptor).use { stream -> stream.readBytes() }
        }
        compose.runOnUiThread {
            compose.activity.setContent {
                MaterialTheme {
                    nav = rememberNavController()
                    NavHost(
                        navController = nav,
                        startDestination = "services",
                        enterTransition = { EnterTransition.None },
                        exitTransition = { ExitTransition.None },
                        popEnterTransition = { EnterTransition.None },
                        popExitTransition = { ExitTransition.None }
                    ) {
                        composable("services") { Text("Fixture services") }
                        composable(Routes.LOCAL_HOME) {
                            browse = hiltViewModel()
                            LocalBrowseScreen(nav, browse)
                        }
                        composable(Routes.LOCAL_PLAYER) { entry ->
                            LocalPlayerScreen(entry.arguments?.getString("url").orEmpty(), nav)
                        }
                    }
                }
            }
        }
        compose.runOnIdle { nav.navigate(Routes.LOCAL_HOME) }
        compose.waitUntil { ::browse.isInitialized }
        val tree = DocumentsContract.buildTreeDocumentUri(requireNotNull(fixture.authority), "root").toString()
        compose.runOnIdle {
            browse.openRoot(LocalMediaRootEntity(tree, "Back navigation fixture", tree, 0, true))
        }
        assertDirectory("Back navigation fixture", 1)
    }

    private fun enterFolder(name: String, depth: Int) {
        compose.onNodeWithText(name).performScrollTo().performClick()
        assertDirectory(name, depth)
    }

    private fun assertDirectory(name: String, depth: Int) {
        compose.waitUntil(10_000) {
            browse.uiState.value.let {
                it.stack.size == depth && it.directoryName == name && !it.loading && it.items.size == 5
            }
        }
        compose.runOnIdle {
            assertEquals(Routes.LOCAL_HOME, nav.currentDestination?.route)
            assertNull(browse.uiState.value.error)
        }
        compose.onNodeWithText("Alpha.mkv").performScrollTo().assertIsDisplayed()
    }
}
