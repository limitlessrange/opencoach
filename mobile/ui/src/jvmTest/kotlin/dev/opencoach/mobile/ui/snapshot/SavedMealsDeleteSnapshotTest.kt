@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package dev.opencoach.mobile.ui.snapshot

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import dev.opencoach.mobile.ui.AppHost
import dev.opencoach.mobile.ui.MealsStage
import dev.opencoach.mobile.ui.gone
import dev.opencoach.mobile.ui.tagged
import dev.opencoach.mobile.ui.waitForTag
import dev.opencoach.mobile.ui.screens.food.MealChangeTags
import dev.opencoach.mobile.ui.screens.food.MealLogTags
import dev.opencoach.mobile.ui.screens.food.MealTags
import dev.opencoach.mobile.ui.theme.PlatformA11y
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * D97 5, the delete question of the change page: it only exists after a tap, which the snapshot harness cannot make, so this one takes the
 * picture from a UI scene (the fonts are the fallback ones, not Archivo: the layout of the card is what it shows). Runs under `:mobile-ui:snapshots` only.
 */
class SavedMealsDeleteSnapshotTest {
    private fun ComposeUiTest.question(a11y: PlatformA11y?, name: String) {
        var host: AppHost? = null
        setContent { MealsStage.Stage(MealsStage.routes(), mutableListOf(), a11y) { host = it; MealsStage.Panel(it) } }
        waitForTag(MealTags.DOOR)
        tagged(MealTags.DOOR).performClick()
        waitForTag(MealTags.row(1))
        tagged(MealTags.row(1)).performScrollTo().performClick()
        waitForTag(MealLogTags.CHANGE)
        tagged(MealLogTags.CHANGE).performScrollTo().performClick()
        waitForTag(MealChangeTags.PAGE)
        tagged(MealChangeTags.DELETE).performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Annuleren") and !hasTestTag(MealChangeTags.CANCEL)).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        check(host != null && !gone(MealChangeTags.PAGE))
        val png = org.jetbrains.skia.Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)
        val file = File(System.getProperty("gc.out") ?: "build/snapshots", "saved-meals/delete-question/$name.png")
        file.parentFile.mkdirs()
        file.writeBytes(requireNotNull(png) { "png of $name" }.bytes)
        assertTrue(file.length() > 5_000, "$name has content")
    }

    @Test
    fun `the delete question on the change page`() = runDesktopComposeUiTest(393, 1700) { question(null, "iphone-light") }

    @Test
    fun `the delete question on the change page at the largest size`() = runDesktopComposeUiTest(393, 5200) { question(PlatformA11y.Ax5, "iphone-ax5-light") }
}
