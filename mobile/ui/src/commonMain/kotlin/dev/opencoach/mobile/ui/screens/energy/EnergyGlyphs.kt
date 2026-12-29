package dev.opencoach.mobile.ui.screens.energy

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.api.EnergyCategory
import dev.opencoach.mobile.api.EnergyIcon
import dev.opencoach.mobile.text.EnergyGlyph

/**
 * The Energie line icons (design docs/design/energy/mock.js): 24 x 24, stroke 1.75, decorative always (the name is the button's own text).
 * The paths are the web's `EnergyIcons.tsx`, one for one.
 */
internal object EnergyPaths {
    private val fixed = mapOf(
        EnergyCategory.VISIT to "M12 8a3 3 0 1 1-6 0 3 3 0 0 1 6 0zM3.5 19c.5-3.5 2.7-5.5 5.5-5.5s5 2 5.5 5.5M19.4 9a2.4 2.4 0 1 1-4.8 0 2.4 2.4 0 0 1 4.8 0zM16.2 13.7c2.5.1 4 1.9 4.4 5.3",
        EnergyCategory.GROCERIES to "M5 8.5h14l-1.2 11.5H6.2zM9 11V7.5a3 3 0 0 1 6 0V11",
        EnergyCategory.THERAPY to "M12 19.5s-7-4.3-7-9.6A3.9 3.9 0 0 1 12 7.6a3.9 3.9 0 0 1 7 2.3c0 5.3-7 9.6-7 9.6z",
        EnergyCategory.NAP to "M12.5 5.5a7 7 0 1 0 6.5 9.5 5.6 5.6 0 0 1-6.5-9.5zM16 3h4l-4 4.5h4",
        EnergyCategory.REST to "M5.5 11V8.5a3 3 0 0 1 3-3h7a3 3 0 0 1 3 3V11M3 12.5a2 2 0 0 1 4 0V14h10v-1.5a2 2 0 0 1 4 0V18H3zM5.5 18v2M18.5 18v2",
        EnergyCategory.SCREEN to "M5 4.5h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2zM9 20h6M12 16.5V20",
    )
    private val pictures = mapOf(
        EnergyIcon.WALK to "M8 3.5c1.6 0 2.4 2 2.4 4.4S9.5 11.8 8 11.8 5.6 10.4 5.6 8 6.4 3.5 8 3.5zM6 14.2h4v1.8a2 2 0 0 1-4 0zM16 7.5c1.6 0 2.4 2 2.4 4.4s-.9 3.9-2.4 3.9-2.4-1.4-2.4-3.8.8-4.5 2.4-4.5zM14 18.2h4v.3a2 2 0 0 1-4 0z",
        EnergyIcon.HOUSE to "M4 11l8-6.5 8 6.5M6 9.5V20h12V9.5M10 20v-5h4v5",
        EnergyIcon.CAR to "M3.5 16v-3.5l2-5h13l2 5V16zM3.5 12.5h17M9.3 16.5a1.8 1.8 0 1 1-3.6 0 1.8 1.8 0 0 1 3.6 0zM18.3 16.5a1.8 1.8 0 1 1-3.6 0 1.8 1.8 0 0 1 3.6 0z",
        EnergyIcon.PEOPLE to "M14.6 7.5a2.6 2.6 0 1 1-5.2 0 2.6 2.6 0 0 1 5.2 0zM7.5 9.5a2 2 0 1 1-4 0 2 2 0 0 1 4 0zM20.5 9.5a2 2 0 1 1-4 0 2 2 0 0 1 4 0zM7.5 19c.4-3.4 2.2-5.2 4.5-5.2s4.1 1.8 4.5 5.2M2.5 18c.3-2.3 1.4-3.6 3-3.8M21.5 18c-.3-2.3-1.4-3.6-3-3.8",
        EnergyIcon.PHONE to "M9.2 2.5h5.6a2.2 2.2 0 0 1 2.2 2.2v14.6a2.2 2.2 0 0 1-2.2 2.2H9.2A2.2 2.2 0 0 1 7 19.3V4.7a2.2 2.2 0 0 1 2.2-2.2zM11 18.5h2",
        EnergyIcon.BOOK to "M4 5.5c2.7-1 5.3-1 8 1 2.7-2 5.3-2 8-1V19c-2.7-1-5.3-1-8 1-2.7-2-5.3-2-8-1zM12 6.5V20",
        EnergyIcon.MUSIC to "M9 18V6l10-2v12M9 18a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0zM19 16a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0z",
        EnergyIcon.PLANT to "M12 21v-9M12 12C12 7.5 9 5 4.5 5 4.5 9.5 7.5 12 12 12zM12 14.5c0-4 2.5-6.5 7-6.5 0 4-2.5 6.5-7 6.5z",
        EnergyIcon.FOOD to "M7 3v8M5 3v5a2 2 0 0 0 4 0V3M7 11v10M17 21V3c-2 1.5-3 4-3 7v3h3",
        EnergyIcon.SPORT to "M20.5 12a8.5 8.5 0 1 1-17 0 8.5 8.5 0 0 1 17 0zM12 3.5v17M3.5 12h17M6 6.2c2.7 2.3 2.7 9.3 0 11.6M18 6.2c-2.7 2.3-2.7 9.3 0 11.6",
        EnergyIcon.CALENDAR to "M5.5 5h13a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM3.5 10h17M8 3v4M16 3v4",
        EnergyIcon.STAR to "M12 3.5l2.6 5.3 5.9.9-4.3 4.1 1 5.8L12 16.9l-5.2 2.7 1-5.8L3.5 9.7l5.9-.9z",
    )

    fun of(category: EnergyCategory): String = fixed[category] ?: pictures.getValue(EnergyIcon.STAR)
    fun of(icon: EnergyIcon): String = pictures[icon] ?: pictures.getValue(EnergyIcon.STAR)
    fun of(glyph: EnergyGlyph): String = when (glyph) {
        is EnergyGlyph.Fixed -> of(glyph.category)
        is EnergyGlyph.Picture -> of(glyph.icon)
    }

    /** The grid's own "+" (design 4.2). */
    const val PLUS = "M12 5v14M5 12h14"
    const val CHEVRON_LEFT = "M15 5l-7 7 7 7"
}

/** One icon, drawn decorative (no semantics): the label next to it names the thing. */
@Composable
internal fun EnergyPathIcon(path: String, color: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    val parsed = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(modifier.size(size)) {
        val k = this.size.width / 24f
        withTransform({ scale(k, k, pivot = Offset.Zero) }) {
            drawPath(parsed, color, style = Stroke(width = 1.75f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** The question mark of the sign (the web's `QUESTION_MARK`), on a 24 x 24 box. */
private const val QUESTION_MARK = "M9.2 9.4a2.9 2.9 0 1 1 4.3 2.5c-1 .5-1.5 1.1-1.5 2.1M12 17.4v.1"

/**
 * The sign of a question (design 2 and 3): a circle with a broken ring (2, eight dashes) and a drawn question mark, `ink` on `surface`. The dot in the
 * chart and the row under it draw the same sign. [halo]: 3 of `surface` around the dot, required where it stands on the blue line (ink on that blue is only
 * 2.5 to 2.7). Decorative: the dot's or the row's own description names it.
 */
@Composable
internal fun QuestionSign(size: Dp, color: Color, surface: Color, modifier: Modifier = Modifier, halo: Boolean = false, ring: Dp? = null) {
    val mark = remember { PathParser().parsePathString(QUESTION_MARK).toPath() }
    Canvas(modifier.size(size)) {
        val k = this.size.width / 24f
        val centre = Offset(this.size.width / 2f, this.size.height / 2f)
        if (halo) drawCircle(surface, radius = 15f * k, center = centre)
        drawCircle(surface, radius = 10.5f * k, center = centre)
        // eight dashes round r 10.5: one period is 2 pi r / 8, the dash a little over half of it
        val period = (2f * kotlin.math.PI.toFloat() * 10.5f) / 8f
        drawCircle(
            color, radius = 10.5f * k, center = centre,
            style = Stroke(width = ring?.toPx() ?: (2f * k), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(period * 0.55f * k, period * 0.45f * k))),
        )
        withTransform({ scale(k, k, pivot = Offset.Zero) }) {
            drawPath(mark, color, style = Stroke(width = 2.25f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun EnergyGlyphIcon(glyph: EnergyGlyph, color: Color, size: Dp = 24.dp) = EnergyPathIcon(EnergyPaths.of(glyph), color, size)

@Composable
internal fun EnergyCategoryIcon(category: EnergyCategory, color: Color, size: Dp = 24.dp) = EnergyPathIcon(EnergyPaths.of(category), color, size)

@Composable
internal fun EnergyPictureIcon(icon: EnergyIcon, color: Color, size: Dp = 24.dp) = EnergyPathIcon(EnergyPaths.of(icon), color, size)
