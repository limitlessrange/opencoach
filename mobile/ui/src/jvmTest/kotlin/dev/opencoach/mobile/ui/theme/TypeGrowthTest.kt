package dev.opencoach.mobile.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #327 (system.md 15.2, "How far text grows in the app"): a role that is not smaller than a text role at the default size is not smaller than it at any
 * size, on the phone and on the iPad, at the default, AX1, AX3, AX5 and ten sizes in between. So a bold role grows as far as its plain twin.
 *
 * Every role of [GcType] has a place below (found by reflection): a new role without one fails [every role of GcType has a place in this test].
 * The named exceptions stand in a shape or a place of their own and are held to their own ceiling instead.
 */
class TypeGrowthTest {
    private fun type(a11y: PlatformA11y, ipad: Boolean) =
        gcType(FontFamily.SansSerif, FontFamily.Monospace, a11y, ipad, FontFamily.Serif to FontFamily.Cursive)

    /** Each text style on its own curve, from the default (t = 0) to AX5 (t = 1). */
    private fun between(t: Float) = PlatformA11y(accessibilitySize = t > 0.4f, scale = { key -> 1f + t * (PlatformA11y.Ax5.scale(key) - 1f) })

    private val sizes: List<Pair<String, PlatformA11y>> =
        listOf("default" to PlatformA11y(), "AX1" to PlatformA11y.Ax1, "AX3" to PlatformA11y.Ax3, "AX5" to PlatformA11y.Ax5) + (1..10).map { i -> "t=${i / 10f}" to between(i / 10f) }

    /** The text roles: what the running text of a screen is set in. */
    private val textRoles = setOf("body", "bodyStrong", "takeaway", "subhead", "subheadRegular", "num", "footnote", "footnoteStrong", "caption")

    /** The roles that grow with the text roles: heads (with `body` once past their own AX3 size), `stat`, `readout`, and the two ends. */
    private val free = setOf(
        "score", "largeTitle", "call", "readout", "stat", "title3", "verdict", "verdictAct", "lede", "ledeTail", "ledeNarrow", "ledeNarrowTail", "answerWord",
    ) + textRoles

    /** The named exceptions and the most each one may be at AX5 (iPhone and iPad). */
    private val ceiling = mapOf("button" to 40f, "dayWord" to 36.4f, "chart" to 17f, "chartKey" to 24f, "chartEnd" to 33f, "tab" to 16f)

    private val energy = setOf("energyText", "energySmall", "energyHead")

    private fun roles(g: GcType): Map<String, TextStyle> =
        GcType::class.java.declaredFields.filter { it.type == TextStyle::class.java }.associate { f ->
            f.isAccessible = true
            f.name to (f.get(g) as TextStyle)
        }

    private fun size(s: TextStyle) = s.fontSize.value

    @Test
    fun `every role of GcType has a place in this test`() {
        val names = roles(type(PlatformA11y(), false)).keys
        val placed = free + ceiling.keys + energy
        assertEquals(emptySet(), names - placed, "a role of GcType without a place here: say whether it grows with the text or is an exception")
        assertEquals(emptySet(), placed - names, "a place here for a role that GcType no longer has")
    }

    @Test
    fun `a role that is not smaller than a text role at the default size is not smaller than it at any size`() {
        listOf(false, true).forEach { ipad ->
            val atDefault = roles(type(PlatformA11y(), ipad))
            sizes.forEach { (name, a11y) ->
                val now = roles(type(a11y, ipad))
                free.forEach { r ->
                    textRoles.forEach { t ->
                        if (size(atDefault.getValue(r)) >= size(atDefault.getValue(t)) - 0.01f) {
                            assertTrue(
                                size(now.getValue(r)) >= size(now.getValue(t)) - 0.01f,
                                "$name (iPad=$ipad): $r ${now.getValue(r).fontSize} is smaller than $t ${now.getValue(t).fontSize}; it was not at the default size",
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `a bold role is exactly as large as its plain twin at every size`() {
        listOf(false, true).forEach { ipad ->
            sizes.forEach { (name, a11y) ->
                val g = type(a11y, ipad)
                assertEquals(size(g.body), size(g.bodyStrong), "$name (iPad=$ipad): bodyStrong")
                assertEquals(size(g.subheadRegular), size(g.subhead), "$name (iPad=$ipad): subhead")
                assertEquals(size(g.footnote), size(g.footnoteStrong), "$name (iPad=$ipad): footnoteStrong")
                assertEquals(g.subheadRegular.lineHeight.value, g.subhead.lineHeight.value, 0.01f, "$name (iPad=$ipad): subhead line")
                assertEquals(g.footnote.lineHeight.value, g.footnoteStrong.lineHeight.value, 0.01f, "$name (iPad=$ipad): footnoteStrong line")
            }
        }
    }

    @Test
    fun `at AX5 the text roles reach the sizes of the design doc`() {
        val g = type(PlatformA11y.Ax5, false)
        val p = type(PlatformA11y.Ax5, true)
        mapOf("body" to 53f, "bodyStrong" to 53f, "takeaway" to 53f, "subhead" to 49f, "subheadRegular" to 49f, "num" to 49f, "footnote" to 44f, "footnoteStrong" to 44f, "readout" to 70f).forEach { (r, s) ->
            assertEquals(s, size(roles(g).getValue(r)), 0.6f, "$r at AX5")
        }
        assertEquals(56f, size(p.body), 0.6f, "body on an iPad at AX5")
        assertEquals(56f, size(p.bodyStrong), 0.6f, "bodyStrong on an iPad at AX5")
        assertEquals(53f, size(g.stat), 0.6f, "stat goes on with body after its own AX3 size, so a value is never under its label")
        assertEquals(30f, size(g.caption), 0.01f, "caption stops at 30: the smallest")
        assertEquals(96f, size(g.score), 0.01f, "score stops at 96: the largest")
    }

    @Test
    fun `the named exceptions stay at their own ceiling at every size, the heads grow no further than body`() {
        listOf(false, true).forEach { ipad ->
            sizes.forEach { (name, a11y) ->
                val now = roles(type(a11y, ipad))
                ceiling.forEach { (r, max) -> assertTrue(size(now.getValue(r)) <= max + 0.01f, "$name (iPad=$ipad): $r ${now.getValue(r).fontSize} is over its ceiling $max") }
                assertTrue(size(now.getValue("caption")) <= 30.01f && size(now.getValue("score")) <= 96.01f, "$name (iPad=$ipad): caption and score keep their ends")
                assertTrue(size(now.getValue("energyHead")) >= size(now.getValue("energyText")) - 0.01f, "$name (iPad=$ipad): energyHead is smaller than energyText")
            }
        }
        val ax5 = roles(type(PlatformA11y.Ax5, false))
        ceiling.forEach { (r, max) -> if (r != "tab") assertEquals(max, size(ax5.getValue(r)), 0.5f, "$r reaches its ceiling at AX5") }
        assertEquals(16f, size(ax5.getValue("tab")), 0.01f, "tab is 16 at an accessibility size")
    }

    @Test
    fun `the words of a chart key are the chart size below the accessibility sizes and grow to 24 at AX5 (#323)`() {
        listOf(false, true).forEach { ipad ->
            val d = roles(type(PlatformA11y(), ipad))
            assertEquals(size(d.getValue("chart")), size(d.getValue("chartKey")), 0.01f, "at the default size the key is the chart size (iPad=$ipad)")
            // Below the accessibility sizes (large but not accessibility) the key keeps the chart cap.
            val xxxl = roles(type(PlatformA11y(scale = { key -> PlatformA11y.Ax5.scale(key) * 0.5f + 0.5f }), ipad))
            assertTrue(size(xxxl.getValue("chartKey")) <= 17.01f, "not an accessibility size: at most 17, was ${xxxl.getValue("chartKey").fontSize}")
        }
        assertEquals(24f, size(roles(type(PlatformA11y.Ax5, false)).getValue("chartKey")), 0.01f, "AX5")
        assertEquals(17f, size(roles(type(PlatformA11y.Ax5, false)).getValue("chart")), 0.01f, "the plot's own words stay at 17")
    }

    @Test
    fun `up to AX3 the new rule changes nothing but the two named places`() {
        // subhead and footnoteStrong were capped at their AX3 size: the same size up to there, so the usual sizes do not move.
        val ax3 = PlatformA11y.Ax3
        val g = type(ax3, false)
        assertEquals(37f, size(g.subhead), 0.01f)
        assertEquals(33f, size(g.footnoteStrong), 0.01f)
        assertEquals(30f, size(g.caption), 0.01f)
        assertEquals(47f, size(g.stat), 0.6f, "stat at AX3 is its own AX3 size")
        val d = type(PlatformA11y(), false)
        assertEquals(15f, size(d.subhead)); assertEquals(13f, size(d.footnoteStrong)); assertEquals(26f, size(d.stat)); assertEquals(13f, size(d.chartEnd))
    }
}
