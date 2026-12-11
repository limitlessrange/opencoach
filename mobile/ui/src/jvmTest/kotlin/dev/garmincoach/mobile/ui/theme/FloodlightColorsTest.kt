package dev.garmincoach.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import dev.garmincoach.mobile.api.CallLevel
import dev.garmincoach.mobile.api.NightStatus
import dev.garmincoach.mobile.api.Status
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.Domain
import dev.garmincoach.mobile.text.StatusText
import dev.garmincoach.mobile.ui.snapshot.BehindNormal
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** V5-1 (docs/design/v5/system.md §2-§5): the day colour of the Today hero, the accent seam and the "hex lives in Colors.kt only" rule. */
class FloodlightColorsTest {
    private val all = listOf(GcColors.Dark, GcColors.Light, GcColors.DarkIc, GcColors.LightIc)

    private fun stepOf(status: Status): Int = StatusText.stair(status, Lang.NL).step

    private fun withLevel(level: CallLevel?): Status {
        val s = BehindNormal.status()
        return s.copy(verdict = s.verdict.copy(call = s.verdict.call.copy(level = level)))
    }

    // ---- the day colour (§4) ----

    @Test
    fun `each readiness call maps to its own day tone`() {
        all.forEach { c ->
            assertEquals(c.day.rust, c.dayTone(stepOf(withLevel(CallLevel.REST))), "Rustdag")
            assertEquals(c.day.rustig, c.dayTone(stepOf(withLevel(CallLevel.EASY))), "Rustige dag")
            assertEquals(c.day.gewoon, c.dayTone(stepOf(withLevel(CallLevel.NORMAL))), "Gewone dag")
            assertEquals(c.day.goed, c.dayTone(stepOf(withLevel(CallLevel.GO))), "Goed om te gaan")
        }
    }

    @Test
    fun `the four day tones are four different panels`() {
        all.forEach { c -> assertEquals(4, listOf(c.day.rust, c.day.rustig, c.day.gewoon, c.day.goed).map { it.fill }.toSet().size, "fills differ") }
    }

    @Test
    fun `no call means no day tone and a neutral hero`() {
        all.forEach { c ->
            assertNull(c.dayTone(stepOf(withLevel(null))), "no call level")
            assertNull(c.dayTone(stepOf(withLevel(CallLevel.UNKNOWN))), "an unknown call level")
            val pending = BehindNormal.status().let { it.copy(night = it.night.copy(status = NightStatus.PENDING)) }
            assertNull(c.dayTone(stepOf(pending)), "the night has not arrived yet")
            assertNull(c.dayTone(0), "step 0")
            assertNull(c.dayTone(5), "a step past the stair")
            assertNull(c.dayTone(-1), "a negative step")
        }
    }

    // ---- the domain hue of an answer label (§5) ----

    @Test
    fun `each answer label takes its own domain hue`() {
        all.forEach { c ->
            assertEquals(c.load, c.domainHue(Domain.PERFORMING))
            assertEquals(c.hrv, c.domainHue(Domain.RECOVERY))
            assertEquals(c.sleep, c.domainHue(Domain.SLEEP))
        }
    }

    // ---- the accent seam (§3) ----

    private val flare = AccentColors(Color(0xFFFF7A1A), Color(0xFF0B0E14), Color(0xFFF08944), Color(0xFF33200F))

    @Test
    fun `the accent seam replaces the four accent fields`() {
        all.forEach { c ->
            val themed = c.withAccent(flare)
            assertEquals(flare, themed.accents)
            assertEquals(c.accents, c.withAccent(c.accents).accents)
        }
    }

    @Test
    fun `a theme changes only the four accent fields and nothing else`() {
        all.forEach { c ->
            val themed = c.withAccent(flare)
            // Put the four accent fields back: what is left must be the very same instance values (neutrals, day, domains, flags).
            val restored = themed.copy(accent = c.accent, onAccent = c.onAccent, accentText = c.accentText, accentTint = c.accentTint)
            assertEquals(c, restored, "the seam touched a field that is not an accent field")
            assertNotEquals(c, themed, "the seam changed nothing")
        }
    }

    // ---- no ad-hoc colours (§8) ----

    @Test
    fun `no hex colour literal exists outside Colors dot kt`() {
        val roots = listOf(File("src/commonMain"), File("src/iosMain")).filter { it.exists() }
        assertTrue(roots.isNotEmpty(), "the ui sources are found from ${File(".").absolutePath}")
        val literal = Regex("""Color\(\s*0[xX]""")
        val offenders = roots.flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "Colors.kt" }.toList() }
            .filter { f -> f.readLines().any { literal.containsMatchIn(it) } }
            .map { it.path }
        assertEquals(emptyList(), offenders, "Color(0x...) belongs in theme/Colors.kt (v5 §8); read a token instead")
    }
}
