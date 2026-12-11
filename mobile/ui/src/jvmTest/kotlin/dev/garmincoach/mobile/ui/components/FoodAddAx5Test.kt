package dev.garmincoach.mobile.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.assertIsDisplayed
import dev.garmincoach.mobile.photo.PhotoSource
import dev.garmincoach.mobile.ui.screens.food.SheetBar
import dev.garmincoach.mobile.ui.theme.GcTheme
import dev.garmincoach.mobile.ui.theme.PlatformA11y
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Eten add sheet at AX5: the bar never overlaps, the method switch never breaks a word, the photo slot and its menu. */
@OptIn(ExperimentalTestApi::class)
class FoodAddAx5Test {
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot

    @Test
    fun `the sheet title and Klaar do not overlap at AX5 and Klaar keeps 44 pt`() = runDesktopComposeUiTest(393, 852) {
        setContent {
            GcTheme(darkOverride = false, a11yOverride = PlatformA11y.Ax5) { SheetBar("Vandaag toevoegen", "Klaar", {}) }
        }
        waitForIdle()
        val title = onNodeWithText("Vandaag toevoegen").bounds()
        val done = onNodeWithText("Klaar", useUnmergedTree = true).bounds()
        assertTrue(!title.overlaps(done), "title $title and Klaar $done overlap")
        val hit = onNodeWithText("Klaar").fetchSemanticsNode().boundsInRoot
        assertTrue(hit.height / density.density >= 43.9f, "Klaar target is ${hit.height / density.density} pt high")
    }

    @Test
    fun `the method switch keeps every word whole at AX5`() = runDesktopComposeUiTest(393, 852) {
        setContent {
            GcTheme(darkOverride = false, a11yOverride = PlatformA11y.Ax5) {
                GcSegmented(listOf("Gepland", "Zoeken", "Beschrijven", "Snel"), 2, {}, compact = true)
            }
        }
        waitForIdle()
        val label = onNodeWithText("Beschrijven", useUnmergedTree = true)
        val lines = label.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }
        assertEquals("Beschrijven", lines)
        // One line: a broken word would double the label's height against a lone "Snel".
        val snel = onNodeWithText("Snel", useUnmergedTree = true).fetchSemanticsNode().size.height
        val besch = label.fetchSemanticsNode().size.height
        assertEquals(snel, besch, "Beschrijven is as high as Snel: it is on one line")
    }

    @Test
    fun `a busy photo slot shows the preparing line and no button`() = runDesktopComposeUiTest(393, 852) {
        setContent { GcTheme(darkOverride = false) { PhotoAttach(null, true, {}, {}, preparing = true) } }
        waitForIdle()
        onNodeWithTag(PhotoTags.PREPARING).assertIsDisplayed()
        onNodeWithText("Foto voorbereiden…").assertIsDisplayed()
        onNodeWithText("Foto").assertDoesNotExist()
    }

    @Test
    fun `with a camera the Foto button opens a menu with two rows that each pick their source`() = runDesktopComposeUiTest(393, 852) {
        val picked = mutableListOf<PhotoSource>()
        setContent { GcTheme(darkOverride = false) { PhotoAttach(null, true, { picked += it }, {}) } }
        waitForIdle()
        onNodeWithTag(PhotoTags.MENU).assertDoesNotExist()
        onNodeWithText("Foto").performClick()
        waitForIdle()
        onNodeWithTag(PhotoTags.TAKE).assertExists()
        onNodeWithTag(PhotoTags.PICK).performClick()
        waitForIdle()
        assertEquals(listOf(PhotoSource.LIBRARY), picked)
        onNodeWithTag(PhotoTags.TAKE).assertDoesNotExist()
    }

    @Test
    fun `without a camera the Foto button opens the library at once`() = runDesktopComposeUiTest(393, 852) {
        val picked = mutableListOf<PhotoSource>()
        setContent { GcTheme(darkOverride = false) { PhotoAttach(null, false, { picked += it }, {}) } }
        waitForIdle()
        onNodeWithText("Foto").performClick()
        waitForIdle()
        assertEquals(listOf(PhotoSource.LIBRARY), picked)
        onNodeWithTag(PhotoTags.TAKE).assertDoesNotExist()
    }
}

private fun Rect.overlaps(o: Rect): Boolean = left < o.right && o.left < right && top < o.bottom && o.top < bottom
