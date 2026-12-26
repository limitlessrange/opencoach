package dev.opencoach.mobile.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.opencoach.mobile.ui.res.Res
import dev.opencoach.mobile.ui.res.archivo_num_600
import dev.opencoach.mobile.ui.res.archivo_num_650
import dev.opencoach.mobile.ui.res.archivo_num_700
import dev.opencoach.mobile.ui.res.archivo_text_400
import dev.opencoach.mobile.ui.res.archivo_text_500
import dev.opencoach.mobile.ui.res.archivo_text_600
import dev.opencoach.mobile.ui.res.archivo_text_650
import dev.opencoach.mobile.ui.res.archivo_text_700
import dev.opencoach.mobile.ui.res.archivo_text_750
import dev.opencoach.mobile.ui.res.archivo_num_640
import dev.opencoach.mobile.ui.res.archivo_text_440
import dev.opencoach.mobile.ui.res.archivo_text_560
import dev.opencoach.mobile.ui.res.archivo_text_640
import dev.opencoach.mobile.ui.res.archivo_text_680
import dev.opencoach.mobile.ui.res.archivo_text_720
import dev.opencoach.mobile.ui.res.archivo_text_760
import dev.opencoach.mobile.ui.res.archivo_w86_760
import dev.opencoach.mobile.ui.res.archivo_w90_720
import org.jetbrains.compose.resources.Font

/**
 * The weights of the static instances each family ships (`composeResources/font`, `fonts/make-fonts.sh`). A role or a `copy(fontWeight)` that
 * names another weight renders at the nearest one (the numerals have no 400: a 400 numeral rendered at 600); `TypeInstancesTest` checks
 * every role of [GcType] against these sets, so keep them in step with the two families below.
 */
val ShippedTextWeights: Set<Int> = setOf(400, 440, 500, 560, 600, 640, 650, 680, 700, 720, 750, 760)
val ShippedNumeralWeights: Set<Int> = setOf(600, 640, 650, 700)

/** Archivo static instances (§11; v4 §3 weight budget): text at width 100, numerals at width 84 tabular lining. */
@Composable
fun gcTextFamily(): FontFamily = FontFamily(
    Font(Res.font.archivo_text_400, FontWeight.W400),
    Font(Res.font.archivo_text_440, FontWeight(440)),
    Font(Res.font.archivo_text_500, FontWeight.W500),
    Font(Res.font.archivo_text_560, FontWeight(560)),
    Font(Res.font.archivo_text_600, FontWeight.W600),
    Font(Res.font.archivo_text_640, FontWeight(640)),
    Font(Res.font.archivo_text_650, FontWeight(650)),
    Font(Res.font.archivo_text_680, FontWeight(680)),
    Font(Res.font.archivo_text_700, FontWeight.W700),
    Font(Res.font.archivo_text_720, FontWeight(720)),
    Font(Res.font.archivo_text_750, FontWeight(750)),
    Font(Res.font.archivo_text_760, FontWeight(760)),
)

@Composable
fun gcNumeralFamily(): FontFamily = FontFamily(
    Font(Res.font.archivo_num_600, FontWeight.W600),
    Font(Res.font.archivo_num_640, FontWeight(640)),
    Font(Res.font.archivo_num_650, FontWeight(650)),
    Font(Res.font.archivo_num_700, FontWeight.W700),
)

/** v4 §3 display widths: the verdict headline and lede at 760 · wdth 86, the answer words at 720 · wdth 90. */
@Composable
fun gcDisplayFamilies(): Pair<FontFamily, FontFamily> = FontFamily(Font(Res.font.archivo_w86_760, FontWeight(760))) to
    FontFamily(Font(Res.font.archivo_w90_720, FontWeight(720)))

/** The type roles of system.md §5, already scaled for Dynamic Type. */
@Immutable
data class GcType(
    val score: TextStyle,
    val largeTitle: TextStyle,
    val call: TextStyle,
    val readout: TextStyle,
    val stat: TextStyle,
    val title3: TextStyle,
    val takeaway: TextStyle,
    val body: TextStyle,
    val bodyStrong: TextStyle,
    val subhead: TextStyle,
    val subheadRegular: TextStyle,
    val footnote: TextStyle,
    val footnoteStrong: TextStyle,
    val caption: TextStyle,
    /** Tab bar labels: 11 pt semibold, never grow with Dynamic Type (§2). */
    val tab: TextStyle,
    /** Chart labels: caption, capped at 17 pt (§5). */
    val chart: TextStyle,
    /** The words of a chart's legend or key (what a mark or a line means): `chart`, but 24 at the accessibility sizes (owner, 2026-12-25). */
    val chartKey: TextStyle,
    /** #327: the value at the end of a chart's line ("41", "72 ms"): footnote strong, 13/18 · 560, stopping at its AX3 size (33) so it stays in the plot. */
    val chartEnd: TextStyle,
    /** v4 §3 `verdict` s1, the headline: 33/35 (wide 48/50), 760 · wdth 86, tracking −1.2 % (wide −1.8 %). */
    val verdict: TextStyle,
    /** v4 §3 `verdict-deck` s2: same size, 440 · wdth 100, in the same ink. */
    val verdictAct: TextStyle,
    /** v4 §3 `lede`: 28/32 (wide 36/40), 760 · wdth 86; the tail 440. */
    val lede: TextStyle,
    val ledeTail: TextStyle,
    /** The lede at the phone size on every device: for a narrow column (the login and password screens, 480 dp max). */
    val ledeNarrow: TextStyle,
    val ledeNarrowTail: TextStyle,
    /** v4 §3 `answer-word`: 25/29 (wide 30/34), 720 · wdth 90. */
    val answerWord: TextStyle,
    /** v5 §4: the Today hero's day word, 20, 760 · wdth 88 (the shipped wdth 86 face), in the day's `sig`. Stops growing at AX3. */
    val dayWord: TextStyle,
    /** v4 §3 `num`: 640 · wdth 84 · tabular. */
    val num: TextStyle,
    /** Buttons, chips and segments (redesign R18): 17/22, 640, Body curve. Fills the Material `labelLarge` slot. */
    val button: TextStyle,
    /**
     * The three Energie roles (ADR 0034 section 11.2; design review E11b M1), used on the Energie screens only: text 20 (floor 28 under large
     * text), small 17 (floor 23) and head 22 (floor 25). They grow with Dynamic Type from the AX1 floor on (never under 16 anywhere).
     */
    val energyText: TextStyle,
    val energySmall: TextStyle,
    val energyHead: TextStyle,
)

/** The Energie type roles by short name, so an Energie screen reads `ET.text`, `ET.small`, `ET.head` (with a strong variant of each). */
object ET {
    private val strong = FontWeight(640)
    private val medium = FontWeight(560)
    val text: TextStyle @Composable get() = Gc.type.energyText
    val textStrong: TextStyle @Composable get() = Gc.type.energyText.copy(fontWeight = strong)
    val small: TextStyle @Composable get() = Gc.type.energySmall
    val smallStrong: TextStyle @Composable get() = Gc.type.energySmall.copy(fontWeight = medium)
    val head: TextStyle @Composable get() = Gc.type.energyHead
}

private const val NUMERAL_FEATURES = "tnum, lnum"

/** V5-2 §15.6: figures that change in place or sit in a column are tabular (web `.num`): the same style with the `tnum, lnum` features. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = NUMERAL_FEATURES)

/**
 * [this] no larger than [limit] (size and line height together); unchanged when it is not larger. Pure, so a test reads it.
 */
fun TextStyle.atMost(limit: TextStyle): TextStyle {
    val own = fontSize.value
    val max = limit.fontSize.value
    return if (own <= max) this else copy(fontSize = limit.fontSize, lineHeight = (lineHeight.value * max / own).sp)
}

/**
 * #327: a word inside a control's shape (a segment, a track, a day cell, a chip, an outlined button, the iPad's sidebar) is at most as large as
 * `button` at an accessibility size, whatever its role: the shape does not grow with the word. At the usual sizes it is [this], untouched.
 */
@Composable
fun TextStyle.inShape(): TextStyle = if (Gc.a11y.accessibilitySize) atMost(Gc.type.button) else this

/**
 * #327 (design review S7): the small bold heading over a text of `subheadRegular` size. At an accessibility size `footnoteStrong` is smaller than the
 * text under it (44 over 49), so the heading is `subhead` there; at the usual sizes it is `footnoteStrong`, untouched.
 */
@Composable
fun headingOverText(): TextStyle = if (Gc.a11y.accessibilitySize) Gc.type.subhead else Gc.type.footnoteStrong

fun gcType(
    text: FontFamily,
    numerals: FontFamily,
    a11y: PlatformA11y,
    iPad: Boolean,
    display: Pair<FontFamily, FontFamily>? = null,
): GcType {
    // Bold Text (v4 §8): 400 → 600, 640 → 760; the static set has every weight this maps to.
    fun bold(w: Int): Int = if (!a11y.boldText) w else when {
        w <= 440 -> 600
        w < 640 -> 680
        else -> 760
    }
    /** The size of `body` at this text size, uncapped (the same arithmetic as the `body` role below). */
    val bodyNow = (if (iPad) 18f else 17f) * a11y.scale(TextStyleKey.Body)
    fun role(size: Float, line: Float, weight: Int, style: TextStyleKey, num: Boolean = false, cap: Float? = null, family: FontFamily? = null, track: Float = 0f, tnum: Boolean = false, head: Boolean = false): TextStyle {
        val scale = a11y.scale(style)
        // #82: a head (`head = true`) is never smaller than `body` at this size (on an iPad the title3 starts below it at AX3).
        val s = (size * scale).let { if (cap != null) minOf(it, cap) else it }.let { if (head) maxOf(it, bodyNow) else it }
        val l = line * (s / size)
        return TextStyle(
            fontFamily = family ?: if (num) numerals else text,
            fontWeight = FontWeight(if (family != null) weight else bold(weight)),
            fontSize = s.sp,
            lineHeight = l.sp,
            letterSpacing = if (track != 0f) track.em else TextUnit.Unspecified,
            fontFeatureSettings = if (num || tnum) NUMERAL_FEATURES else null,
        )
    }
    /**
     * An Energie role: [base] at the default size, [floor] at the AX1 floor of "Grote letters", then [step] more per AX1 step on to
     * the AX3 size the system gives (no further). [step] keeps the AX2-AX5 sizes of before ADR 0035 B11 (base 20/17/22), so the smaller
     * default does not make the largest sizes larger (B11 review: "Klopt grotendeels" wrapped at AX5).
     */
    fun energy(base: Float, floor: Float, line: Float, weight: Int, step: Float): TextStyle {
        val ax1 = PlatformA11y.Ax1.scale(TextStyleKey.Body) - 1f
        fun ratio(scale: Float) = ((scale - 1f) / ax1).coerceAtLeast(0f)
        val r = minOf(ratio(a11y.scale(TextStyleKey.Body)), ratio(PlatformA11y.Ax3.scale(TextStyleKey.Body)))
        val s = if (r <= 1f) base + (floor - base) * r else floor + step * (r - 1f)
        return TextStyle(fontFamily = text, fontWeight = FontWeight(bold(weight)), fontSize = s.sp, lineHeight = (line * s / base).sp)
    }
    val w86 = display?.first
    val w90 = display?.second
    /** Display roles stop growing at their AX3 size (the table of [PlatformA11y.Ax3]): a 33 pt verdict at AX5 would not fit a phone line. */
    fun ax3(size: Float, style: TextStyleKey): Float = size * PlatformA11y.Ax3.scale(style)
    /**
     * #82: a head is never smaller than the text under it, at any text size. Its cap is the larger of its own AX3 size and the size of
     * `body` at this moment, so it grows on with `body` after AX3 and stops where `body` stops. The same goes for `stat` (a value is never
     * under its label, #327). Only the named exceptions of #327 keep [ax3]: `button`, `dayWord`, `caption` and the chart roles.
     */
    fun headCap(size: Float, style: TextStyleKey): Float = maxOf(ax3(size, style), bodyNow)
    return GcType(
        score = role(64f, 58f, 700, TextStyleKey.LargeTitle, num = true, cap = 96f),
        largeTitle = if (iPad) role(30f, 33f, 750, TextStyleKey.LargeTitle, head = true, cap = headCap(30f, TextStyleKey.LargeTitle)) else role(32f, 35f, 750, TextStyleKey.LargeTitle, head = true, cap = headCap(32f, TextStyleKey.LargeTitle)),
        call = if (iPad) role(30f, 34f, 750, TextStyleKey.Title1, head = true, cap = headCap(30f, TextStyleKey.Title1)) else role(28f, 32f, 750, TextStyleKey.Title1, head = true, cap = headCap(28f, TextStyleKey.Title1)),
        readout = if (iPad) role(38f, 40f, 650, TextStyleKey.Title1, num = true) else role(34f, 36f, 650, TextStyleKey.Title1, num = true),
        // #327: a value is never under its label: `stat` grows on past its AX3 size with `body`, as a head does.
        stat = role(26f, 29f, 650, TextStyleKey.Title2, num = true, cap = headCap(26f, TextStyleKey.Title2)),
        title3 = role(22f, 26f, 700, TextStyleKey.Title2, head = true, cap = headCap(22f, TextStyleKey.Title2)),
        // v4 §3 `title` 17/23 680 (panel heads, card titles).
        takeaway = role(17f, 23f, 680, TextStyleKey.Headline),
        body = if (iPad) role(18f, 26f, 400, TextStyleKey.Body) else role(17f, 24f, 400, TextStyleKey.Body),
        bodyStrong = if (iPad) role(18f, 26f, 640, TextStyleKey.Body) else role(17f, 24f, 640, TextStyleKey.Body),
        // #327: a bold role grows as far as its plain twin (`subhead` as `subheadRegular`, `footnoteStrong` as `footnote`), whatever the weight:
        // a bold name is never smaller than the plain text beside or under it (TypeGrowthTest, every role at every size). `caption` is the
        // smallest text and stops at its AX3 size, 30: nothing overtakes it; `button` below and `chart` stand in shapes of their own.
        subhead = role(15f, 21f, 560, TextStyleKey.Subheadline),
        subheadRegular = role(15f, 21f, 400, TextStyleKey.Subheadline),
        footnote = role(13f, 18f, 400, TextStyleKey.Footnote),
        footnoteStrong = role(13f, 18f, 560, TextStyleKey.Footnote),
        caption = role(12f, 14f, 560, TextStyleKey.Caption1, cap = ax3(12f, TextStyleKey.Caption1)),
        // Under "Grote letters" the tab labels are 16 (ADR 0034 D1); otherwise 11 and fixed (§2).
        tab = if (a11y.accessibilitySize) TextStyle(fontFamily = text, fontWeight = FontWeight.W600, fontSize = 16.sp, lineHeight = 19.sp)
        else TextStyle(fontFamily = text, fontWeight = FontWeight.W600, fontSize = 11.sp, lineHeight = 14.sp),
        // V5-2 §15.6: axis and caption figures ("4 weken", "748") are tabular.
        chart = role(12f, 14f, 560, TextStyleKey.Caption2, cap = 17f, tnum = true),
        // Owner, 2026-12-25: the words that say what a mark or line means (legend, key) grow on to 24 at an accessibility size; below it they are `chart`.
        chartKey = role(12f, 14f, 560, TextStyleKey.Caption2, cap = if (a11y.accessibilitySize) 24f else 17f, tnum = true),
        chartEnd = role(13f, 18f, 560, TextStyleKey.Footnote, cap = ax3(13f, TextStyleKey.Footnote)),
        verdict = if (iPad) role(48f, 50f, 760, TextStyleKey.LargeTitle, family = w86, track = -0.018f, head = true, cap = headCap(48f, TextStyleKey.LargeTitle)) else role(33f, 35f, 760, TextStyleKey.LargeTitle, family = w86, track = -0.012f, head = true, cap = headCap(33f, TextStyleKey.LargeTitle)),
        verdictAct = if (iPad) role(48f, 50f, 440, TextStyleKey.LargeTitle, track = -0.018f, head = true, cap = headCap(48f, TextStyleKey.LargeTitle)) else role(33f, 35f, 440, TextStyleKey.LargeTitle, track = -0.012f, head = true, cap = headCap(33f, TextStyleKey.LargeTitle)),
        lede = if (iPad) role(36f, 40f, 760, TextStyleKey.Title1, family = w86, track = -0.012f, head = true, cap = headCap(36f, TextStyleKey.Title1)) else role(28f, 32f, 760, TextStyleKey.Title1, family = w86, track = -0.01f, head = true, cap = headCap(28f, TextStyleKey.Title1)),
        ledeTail = if (iPad) role(36f, 40f, 440, TextStyleKey.Title1, head = true, cap = headCap(36f, TextStyleKey.Title1)) else role(28f, 32f, 440, TextStyleKey.Title1, head = true, cap = headCap(28f, TextStyleKey.Title1)),
        ledeNarrow = role(28f, 32f, 760, TextStyleKey.Title1, family = w86, track = -0.01f, head = true, cap = headCap(28f, TextStyleKey.Title1)),
        ledeNarrowTail = role(28f, 32f, 440, TextStyleKey.Title1, head = true, cap = headCap(28f, TextStyleKey.Title1)),
        answerWord = if (iPad) role(30f, 34f, 720, TextStyleKey.Title2, family = w90, head = true, cap = headCap(30f, TextStyleKey.Title2)) else role(25f, 29f, 720, TextStyleKey.Title2, family = w90, head = true, cap = headCap(25f, TextStyleKey.Title2)),
        dayWord = role(20f, 24f, 760, TextStyleKey.Title2, family = w86, track = -0.005f, cap = ax3(20f, TextStyleKey.Title2)),
        num = role(15f, 21f, 640, TextStyleKey.Subheadline, num = true),
        button = role(17f, 22f, 640, TextStyleKey.Body, cap = ax3(17f, TextStyleKey.Body)),
        // ADR 0035 B11: the app's normal sizes while "Grote letters" is off; the AX1 floors (large text) are unchanged.
        energyText = if (iPad) energy(18f, 28f, 26f, 400, step = 8f) else energy(17f, 28f, 24f, 400, step = 8f),
        energySmall = energy(15f, 23f, 21f, 400, step = 6f),
        // #82: the head is the size of `energyText` (told apart by its weight), never smaller than the text under it.
        energyHead = energy(20f, 28f, 25f, 680, step = 8f),
    )
}
