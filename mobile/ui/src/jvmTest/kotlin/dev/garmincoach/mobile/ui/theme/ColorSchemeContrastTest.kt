package dev.garmincoach.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import dev.garmincoach.mobile.ui.components.KnobShape
import dev.garmincoach.mobile.ui.components.TrackInset
import dev.garmincoach.mobile.ui.components.switchSelection
import androidx.compose.ui.unit.dp
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * WCAG contrast of the v5 "Floodlight" colour pairs (docs/design/v5/system.md §2.6) in all four instances (dark, light, dark IC, light IC):
 * text at least 4.5 : 1 (1.4.3), 7 : 1 in the Increase Contrast sets; borders and graphics at least 3 : 1 (1.4.11), 4.5 : 1 in IC. Reads the
 * real [gcColorScheme], [switchSelection] and the token table, so a slot mapped to a weaker token fails here.
 */
class ColorSchemeContrastTest {
    private val palettes = mapOf("light" to GcColors.Light, "dark" to GcColors.Dark, "light-ic" to GcColors.LightIc, "dark-ic" to GcColors.DarkIc)

    private fun lin(v: Float): Double = v.toDouble().let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
    private fun luminance(c: Color) = 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = luminance(a).let { x -> luminance(b).let { y -> maxOf(x, y) to minOf(x, y) } }
        return (hi + 0.05) / (lo + 0.05)
    }

    /** §2.6 "Need": text 4.5 (IC 7), graphics 3 (IC 4.5). */
    private fun text(c: GcColors) = if (c.highContrast) 7.0 else 4.5
    private fun graphic(c: GcColors) = if (c.highContrast) 4.5 else 3.0

    private fun check(name: String, what: String, a: Color, b: Color, need: Double) =
        assertTrue(contrast(a, b) >= need, "$name: $what is ${"%.2f".format(contrast(a, b))}, needs $need")

    @Test
    fun `every text pair of the Material scheme reaches the AA text ratio`() {
        palettes.forEach { (name, c) ->
            val s = gcColorScheme(c)
            val pairs = mapOf(
                "onPrimary/primary (button, switch on)" to (s.onPrimary to s.primary),
                "onSecondaryContainer/secondaryContainer (selected segment, chip)" to (s.onSecondaryContainer to s.secondaryContainer),
                "onPrimaryContainer/primaryContainer" to (s.onPrimaryContainer to s.primaryContainer),
                "onBackground/background" to (s.onBackground to s.background),
                "onSurface/surface" to (s.onSurface to s.surface),
                "onSurface/surfaceContainerHigh (field fill)" to (s.onSurface to s.surfaceContainerHigh),
                "onSurfaceVariant/surface (supporting text)" to (s.onSurfaceVariant to s.surface),
                "onSurfaceVariant/surfaceContainerHigh" to (s.onSurfaceVariant to s.surfaceContainerHigh),
                "onSurfaceVariant/background" to (s.onSurfaceVariant to s.background),
                "onError/error" to (s.onError to s.error),
                "onErrorContainer/errorContainer" to (s.onErrorContainer to s.errorContainer),
                "inverseOnSurface/inverseSurface" to (s.inverseOnSurface to s.inverseSurface),
                "onSecondary/secondary" to (s.onSecondary to s.secondary),
                "onTertiary/tertiary" to (s.onTertiary to s.tertiary),
                "onTertiaryContainer/tertiaryContainer" to (s.onTertiaryContainer to s.tertiaryContainer),
                // Not a Material role: placeholder, › and captions are ink3 on the grounds they sit on.
                "ink3 on surface" to (c.ink3 to s.surface),
                "ink3 on surface2 (placeholder in a field)" to (c.ink3 to s.surfaceContainerHigh),
                "ink3 on bg" to (c.ink3 to s.background),
                "ink2 on bg" to (c.ink2 to s.background),
            )
            pairs.forEach { (what, p) -> check(name, what, p.first, p.second, text(c)) }
        }
    }

    @Test
    fun `borders and controls of the Material scheme reach the AA non-text ratio on every ground they sit on`() {
        palettes.forEach { (name, c) ->
            val s = gcColorScheme(c)
            val pairs = mapOf(
                "outline on surface (field, button, checkbox)" to (s.outline to s.surface),
                "outline on surface2 (field fill, switch track)" to (s.outline to s.surfaceContainerHigh),
                "outline on bg (segmented row, chip)" to (s.outline to s.background),
                "switch off thumb ink3 on its surface2 track" to (c.ink3 to s.surfaceContainerHigh),
                "primary (switch on, checkbox on) on surface" to (s.primary to s.surface),
                "selected segment ink on surface" to (s.secondaryContainer to s.surface),
            )
            pairs.forEach { (what, p) -> check(name, what, p.first, p.second, graphic(c)) }
        }
    }

    /**
     * D72, v5 §2.7: the chosen segment is a `surface` knob on a `surface2` track, marked by its `accent-text` ring (a graphic on the track and on the
     * knob, 1.4.11), its label 4.5 : 1 on the knob; the fill alone is not the cue. Reads the real [switchSelection].
     */
    @Test
    fun `the chosen switch segment stands out from its track in every palette`() {
        palettes.forEach { (name, c) ->
            val sel = switchSelection(c)
            check(name, "the chosen segment's label on its fill", sel.label, sel.fill, text(c))
            check(name, "the chosen segment's accent-text ring on the track", c.accentText, sel.track, graphic(c))
            check(name, "the chosen segment's accent-text ring on the knob", c.accentText, sel.fill, graphic(c))
            // V5-2 §15.2: `surface` knob on a `surface2` track in BOTH modes (the app used `bg` in dark); in dark the knob is the darker
            // one, so the cue is the ring and weight, and the knob still has to differ from its track.
            // This replaces "the knob is lighter than the track": per §15.2 dark's knob is darker than its track BY DESIGN. The state cue is the
            // accent-text ring plus the label weight, which the ring-on-track, ring-on-knob and label-on-fill checks above cover.
            assertTrue(sel.fill == c.surface && sel.track == c.surface2, "$name: knob is surface and track is surface2")
            assertTrue(contrast(sel.fill, sel.track) > 1.0, "$name: the knob must differ from its track")
        }
    }

    /** D72: every track carries a 1 dp `hair` ring, so a dark track on a `bg` page does not vanish; the knob is one inset rounded shape. */
    @Test
    fun `the track ring is visible on the page and the knob is one inset rounded shape`() {
        palettes.forEach { (name, c) ->
            val sel = switchSelection(c)
            // v5 §2.6: `hair` is decorative (it carries nothing alone; the cue is the accent-text ring above), so the floor is 1.10, not v4's 1.15.
            assertTrue(contrast(c.hair, sel.track) >= 1.10, "$name: the track ring is ${"%.2f".format(contrast(c.hair, sel.track))} against its track, needs 1.10")
            assertTrue(contrast(c.hair, c.bg) >= 1.15, "$name: the ring is ${"%.2f".format(contrast(c.hair, c.bg))} against the page, needs 1.15")
        }
        assertTrue(KnobShape == androidx.compose.foundation.shape.RoundedCornerShape(7.dp), "the knob is rounded on all four corners (7 dp)")
        assertTrue(TrackInset.value >= 3f, "the knob is inset inside the track")
    }

    @Test
    fun `the decorative hairline stays out of the border slot`() {
        palettes.forEach { (name, c) ->
            val s = gcColorScheme(c)
            assertTrue(s.outlineVariant == c.hair && s.outline == c.edge, "$name: outline must be edge and outlineVariant the hairline")
            assertTrue(s.surfaceTint == Color.Transparent, "$name: no tonal tint")
        }
    }

    /** §2.6 neutral rows: ink, ink2, ink3 on surface and bg, ink3 on surface2; edge on surface and bg as graphics. */
    @Test
    fun `the v5 neutrals reach their table minimums in all four instances`() {
        palettes.forEach { (name, c) ->
            listOf("ink" to c.ink, "ink2" to c.ink2, "ink3" to c.ink3).forEach { (n, ink) ->
                check(name, "$n / surface", ink, c.surface, text(c))
                check(name, "$n / bg", ink, c.bg, text(c))
            }
            check(name, "ink3 / surface2", c.ink3, c.surface2, text(c))
            check(name, "edge / surface", c.edge, c.surface, graphic(c))
            check(name, "edge / bg", c.edge, c.bg, graphic(c))
        }
    }

    /** §2.6 accent rows: the primary's label, links and focus on both grounds, and the ink on the pressed wash. */
    @Test
    fun `the accent pairs reach their table minimums in all four instances`() {
        palettes.forEach { (name, c) ->
            check(name, "on-accent / accent (button label)", c.onAccent, c.accent, text(c))
            check(name, "accent-text / surface (links, focus)", c.accentText, c.surface, text(c))
            check(name, "accent-text / bg", c.accentText, c.bg, text(c))
            check(name, "ink / accent-tint", c.ink, c.accentTint, text(c))
        }
    }

    /** V5-3 §2.5 Ink & volt: the light fill is its own boundary on both grounds (no edge), and the hue label reads on the resting and the pressed fill. */
    @Test
    fun `the ink Primary of every theme reaches its minimums in light and light IC`() {
        listOf("light" to GcColors.Light, "light-ic" to GcColors.LightIc).forEach { (set, base) ->
            AccentTheme.entries.forEach { t ->
                val c = base.themed(t)
                val name = "$set/$t"
                check(name, "fill / surface", c.accent, c.surface, graphic(c))
                check(name, "fill / bg", c.accent, c.bg, graphic(c))
                check(name, "label / fill", c.onAccent, c.primaryFill(pressed = false), text(c))
                check(name, "pressed label / pressed fill", c.onAccent, c.primaryFill(pressed = true), if (c.highContrast) 7.0 else 4.5)
            }
        }
    }

    /** §2.6 day rows: the verdict ink, "Gereedheid" ink2 and the day word and stair `sig` on the day's fill, for each of the four states. */
    @Test
    fun `every day tone reaches its table minimums in all four instances`() {
        palettes.forEach { (name, c) ->
            mapOf("rust" to c.day.rust, "rustig" to c.day.rustig, "gewoon" to c.day.gewoon, "goed" to c.day.goed).forEach { (state, t) ->
                check(name, "day $state ink / fill", t.ink, t.fill, text(c))
                check(name, "day $state ink2 / fill", t.ink2, t.fill, text(c))
                check(name, "day $state sig / fill", t.sig, t.fill, text(c))
            }
        }
    }

    /** §2.6 domain rows: each hue as text on surface and its tint, as a graphic on bg; ink and ink2 on each tint. */
    @Test
    fun `every domain hue and tint reaches its table minimums in all four instances`() {
        palettes.forEach { (name, c) ->
            mapOf(
                "sleep" to (c.sleep to c.sleepTint), "hrv" to (c.hrv to c.hrvTint), "rhr" to (c.rhr to c.rhrTint), "bb" to (c.bb to c.bbTint),
                "load" to (c.load to c.loadTint), "food" to (c.food to c.foodTint), "weight" to (c.weight to c.weightTint),
            ).forEach { (m, p) ->
                val (hue, tint) = p
                check(name, "$m / surface", hue, c.surface, text(c))
                check(name, "$m / its tint", hue, tint, text(c))
                check(name, "$m / bg", hue, c.bg, graphic(c))
                check(name, "ink / $m-tint", c.ink, tint, text(c))
                check(name, "ink2 / $m-tint", c.ink2, tint, text(c))
            }
        }
    }
}
