package dev.opencoach.mobile.ui.screens.login

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import dev.opencoach.mobile.ui.components.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import kotlin.time.TimeSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.opencoach.mobile.ui.icons.GcIcons
import dev.opencoach.mobile.ui.theme.Gc
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The timings of the login entry animation (docs/design/brand/login.md "Entry animation"), as pure functions of the milliseconds since the
 * block appeared. Each returns the eased progress of its part: 0 before the start, 1 after the end (the tip's easing overshoots past 1).
 */
internal object AuthIntroTiming {
    private val RING = CubicBezierEasing(0.55f, 0f, 0.25f, 1f)
    private val TIP = CubicBezierEasing(0.2f, 1.6f, 0.4f, 1f)
    private val GHOST = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
    private val EASE_OUT = CubicBezierEasing(0f, 0f, 0.58f, 1f)

    const val RING_MS = 700f
    const val TIP_START = 560f
    const val TIP_MS = 420f
    const val GHOST_START = 650f
    const val GHOST_MS = 900f
    const val NAME_START = 620f
    const val NAME_MS = 420f
    const val FORM_START = 720f
    const val FORM_STEP = 34f
    const val FORM_MS = 420f

    /** The form's items in order: title, intro, three labels and three fields, the Primary. */
    const val FORM_ITEMS = 9

    /** The last form item (index 8) starts at 720 + 8 x 34 = 992 ms and ends at 1412 ms. */
    const val FORM_END = FORM_START + (FORM_ITEMS - 1) * FORM_STEP + FORM_MS

    /** The ghost ends at 650 + 900 = 1550 ms. */
    const val GHOST_END = GHOST_START + GHOST_MS

    /** Everything is in its place from here on: the later of the form's end and the ghost's end (the ghost, 1550 ms; a test pins it). */
    const val END_MS = GHOST_END

    private fun part(ms: Float, start: Float, length: Float): Float = ((ms - start) / length).coerceIn(0f, 1f)

    fun ring(ms: Float): Float = RING.transform(part(ms, 0f, RING_MS))
    fun tip(ms: Float): Float = TIP.transform(part(ms, TIP_START, TIP_MS))
    fun ghost(ms: Float): Float = GHOST.transform(part(ms, GHOST_START, GHOST_MS))
    fun name(ms: Float): Float = EASE_OUT.transform(part(ms, NAME_START, NAME_MS))
    fun formItem(ms: Float, index: Int): Float = EASE_OUT.transform(part(ms, FORM_START + index * FORM_STEP, FORM_MS))
}

/** Milliseconds on a monotonic clock since the first call; the default time source of [AuthIntro]. */
private val monotonicOrigin = TimeSource.Monotonic.markNow()
private fun monotonicMs(): Long = monotonicOrigin.elapsedNow().inWholeMilliseconds

/**
 * The entry animation of this app launch. It lives on the app host, above the auth screens, and holds the TIME the intro started, so a second
 * composition (the iOS shell shows "checking" and "login" as two separate screens, each with its own frame clock) continues from the time
 * already elapsed instead of starting again or jumping to the end. [now] is the time source in ms (a monotonic clock; a test passes the test
 * clock). The form's stagger plays once, when the form first appears ([formPlayed]). Plain fields: read once while composing, never observed.
 */
class AuthIntro(private val now: () -> Long = ::monotonicMs) {
    private var startedAt: Long? = null
    private var finished = false
    internal var formPlayed = false

    /** Milliseconds since the block first appeared (the first call starts the intro); the end once [finish]ed. */
    internal fun elapsedMs(): Float {
        if (finished) return AuthIntroTiming.END_MS
        val start = startedAt ?: now().also { startedAt = it }
        return (now() - start).toFloat().coerceIn(0f, AuthIntroTiming.END_MS)
    }

    /** The intro has played: everything is in its final state (the JVM snapshots; a bare screen). */
    fun finish() {
        finished = true
        formPlayed = true
    }

    companion object {
        fun alreadyPlayed(): AuthIntro = AuthIntro().also { it.finish() }
    }
}

/** The auth intro of this app launch; [dev.opencoach.mobile.ui.App] and the iOS screens provide the host's. The default is inert: already played, shared by nobody's state. */
val LocalAuthIntro = staticCompositionLocalOf { AuthIntro.alreadyPlayed() }

/** The milliseconds of the form's stagger; a constant at the end where nothing animates. */
internal val LocalFormIntroMs = compositionLocalOf<State<Float>> { object : State<Float> { override val value: Float = AuthIntroTiming.END_MS } }

/** One form item that rises 10 and fades in with its place [index] in the stagger; its layout never moves (a draw-phase layer). */
@Composable
internal fun Modifier.formRise(index: Int): Modifier {
    val ms = LocalFormIntroMs.current
    return graphicsLayer {
        val p = AuthIntroTiming.formItem(ms.value, index)
        alpha = p
        translationY = (1f - p) * 10.dp.toPx()
    }
}

/** The ring and the tip as paths of the 100 grid, parsed from the strings of [GcIcons]. */
private val ringPath: Path by lazy { PathParser().parsePathString(GcIcons.OPEN_COACH_RING).toPath() }
private val tipPath: Path by lazy { PathParser().parsePathString(GcIcons.OPEN_COACH_TIP).toPath() }

/** The wedge from the centre that the ring sweep shows: starts at -50 degrees (just past the slit, upper right) and goes clockwise by [fraction] of a turn. */
private fun sweepWedge(fraction: Float): Path = Path().apply {
    val start = -50f
    val r = 80f
    val rad = start * PI.toFloat() / 180f
    moveTo(50f, 50f)
    lineTo(50f + r * cos(rad), 50f + r * sin(rad))
    arcTo(Rect(50f - r, 50f - r, 50f + r, 50f + r), start, 360f * fraction, false)
    close()
}

/**
 * The mark in [color] at the size of this scope. [ring] is how much of the ring is swept on (a clip of the same ring path, 1 = all); [tip]
 * is the tip's eased progress (0 = invisible, small and toward the centre; 1 = in its place; above 1 the overshoot).
 */
internal fun DrawScope.drawOpenCoachMark(color: Color, ring: Float = 1f, tip: Float = 1f) {
    val unit = size.minDimension / 100f
    scale(unit, unit, pivot = Offset.Zero) {
        if (ring >= 1f) drawPath(ringPath, color)
        else if (ring > 0f) withTransform({ clipPath(sweepWedge(ring)) }) { drawPath(ringPath, color) }
        if (tip > 0f) {
            // The tip's box is x 57.02..100, y 0..44.48: it starts 40 % of its own width toward the centre (left) and 40 % of its height down.
            val boxW = 100f - 57.02f
            val boxH = 44.48f
            withTransform({
                translate((tip - 1f) * 0.4f * boxW, (1f - tip) * 0.4f * boxH)
                scale(0.5f + 0.5f * tip, 0.5f + 0.5f * tip, Offset(57.02f + boxW / 2f, boxH / 2f))
            }) { drawPath(tipPath, color, alpha = tip.coerceIn(0f, 1f)) }
        }
    }
}

internal const val BRAND_MARK_TAG = "brand-mark"
internal const val BRAND_NAME_TAG = "brand-name"
internal const val BRAND_GHOST_TAG = "brand-ghost"

/** A clock from [from] ms to the end of the intro in real time; at the end at once when [from] is there already. */
@Composable
private fun rememberIntroClock(from: Float): State<Float> {
    val clock = remember { Animatable(from) }
    if (from < AuthIntroTiming.END_MS) {
        LaunchedEffect(Unit) { clock.animateTo(AuthIntroTiming.END_MS, tween((AuthIntroTiming.END_MS - from).toInt().coerceAtLeast(1), easing = LinearEasing)) }
    }
    return clock.asState()
}

/**
 * The block's clock in ms since the intro started ([AuthIntro], above both auth screens): a second screen continues from the time already
 * elapsed, it never starts again or jumps to the end. At the end at once under Reduce Motion.
 */
@Composable
internal fun rememberBrandClock(): State<Float> {
    val intro = LocalAuthIntro.current
    val reduced = Gc.motion.reduced
    val from = remember { if (reduced) AuthIntroTiming.END_MS else intro.elapsedMs() }
    return rememberIntroClock(from)
}

/**
 * The form stagger's clock: plays once per app launch ([AuthIntro.formPlayed]), when the login form first appears. It continues the intro's
 * time (the form's items start at 720 ms, so they are still invisible when the form appears earlier); a form that appears after 700 ms starts
 * at 700 so its items still rise in.
 */
@Composable
internal fun rememberFormClock(): State<Float> {
    val intro = LocalAuthIntro.current
    val reduced = Gc.motion.reduced
    val from = remember {
        if (reduced || intro.formPlayed) AuthIntroTiming.END_MS else intro.elapsedMs().coerceAtMost(AuthIntroTiming.FORM_START - 20f)
    }
    SideEffect { intro.formPlayed = true }
    return rememberIntroClock(from)
}

/**
 * The auth brand block (docs/design/brand/login.md): the 76 dp mark in the readable accent, 14 dp under it "OpenCoach" 30/36, then 28 dp of air.
 * Mark and name are a lockup and ignore Dynamic Type and Grote letters. One VoiceOver element "OpenCoach"; the mark is decoration. The entry
 * animation ([clock]) plays only the first time in an app launch, and never under Reduce Motion (the final state at once).
 */
@Composable
internal fun BrandBlock(clock: State<Float>) {
    val c = Gc.colors
    // One element "OpenCoach": the children are cleared, so a reader cannot read the name a second time.
    Column(Modifier.clearAndSetSemantics { contentDescription = "OpenCoach" }) {
        Canvas(Modifier.size(76.dp).testTag(BRAND_MARK_TAG)) {
            drawOpenCoachMark(c.accentText, ring = AuthIntroTiming.ring(clock.value), tip = AuthIntroTiming.tip(clock.value))
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "OpenCoach",
            style = Gc.type.answerWord.copy(fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.01).em),
            color = c.ink,
            modifier = Modifier.testTag(BRAND_NAME_TAG).graphicsLayer {
                val p = AuthIntroTiming.name(clock.value)
                alpha = p
                translationY = (1f - p) * 10.dp.toPx()
            },
        )
        Spacer(Modifier.height(28.dp))
    }
}

/** The insets the ghost adds back to hang from the screen's corner; null = the system's safe drawing insets (a test provides its own). */
internal val LocalGhostInsets = compositionLocalOf<WindowInsets?> { null }

/**
 * The ghost mark (docs/design/brand/login.md): the whole mark 330 dp, tied to the screen's top-right corner (a child of the full-screen box, not of the
 * 480 dp column), 120 dp past the right edge and 70 dp above the top, in `surface2` in light and `surface` in dark. Behind the page, no semantics,
 * no taps. It ignores Dynamic Type; it fades in and slides from (+40, -20) once. The iOS root pads for the safe area, so the ghost adds the top and
 * end insets back and hangs from the screen's corner, not the safe area's.
 */
@Composable
internal fun BoxScope.GhostMark(clock: State<Float>) {
    val c = Gc.colors
    val color = if (c.isDark) c.surface else c.surface2
    val insets = LocalGhostInsets.current ?: WindowInsets.safeDrawing
    val density = LocalDensity.current
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val top = insets.getTop(density)
    val end = if (ltr) insets.getRight(density, LayoutDirection.Ltr) else insets.getLeft(density, LayoutDirection.Rtl)
    Canvas(
        Modifier.align(Alignment.TopEnd).offset { IntOffset(120.dp.roundToPx() + end, -70.dp.roundToPx() - top) }.size(330.dp)
            .graphicsLayer {
                val p = AuthIntroTiming.ghost(clock.value)
                alpha = p
                translationX = (1f - p) * 40.dp.toPx()
                translationY = -(1f - p) * 20.dp.toPx()
            }
            .testTag(BRAND_GHOST_TAG).clearAndSetSemantics { },
    ) { drawOpenCoachMark(color) }
}
