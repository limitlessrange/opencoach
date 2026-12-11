package dev.garmincoach.mobile.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

// Our own simple line icons (24 × 24, 1.6 stroke), drawn for this app: no Apple SF Symbols, no Material icon set
// (design v2 §14: own line icons). Tinted by the caller (Icon(tint = ...)), so the stroke colour here is a placeholder.

private fun icon(name: String, block: PathBuilder.() -> Unit): ImageVector =
    ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.6f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
        .build()

/** The three cairn stones of docs/design/v3/final/cairn.svg (24 grid). */
private fun PathBuilder.cairnStones() {
    moveTo(3.5f, 20.25f)
    curveTo(2.2f, 20.25f, 2f, 17.95f, 3.2f, 16.75f); curveTo(4.6f, 15.45f, 8.6f, 15.15f, 12.5f, 15.25f)
    curveTo(16.6f, 15.35f, 20.2f, 15.75f, 21.2f, 17.15f); curveTo(22f, 18.35f, 21.4f, 20.25f, 20f, 20.25f); close()
    moveTo(6f, 14.35f)
    curveTo(4.7f, 14.35f, 4.5f, 12.35f, 5.5f, 11.35f); curveTo(6.6f, 10.25f, 9f, 9.95f, 11.2f, 10.05f)
    curveTo(13.6f, 10.15f, 15.9f, 10.55f, 16.4f, 11.75f); curveTo(16.9f, 13.15f, 16.3f, 14.35f, 15.1f, 14.35f); close()
    moveTo(9.6f, 9.15f)
    curveTo(8.5f, 9.15f, 8.4f, 7.75f, 9.3f, 6.95f); curveTo(10.4f, 6.05f, 12.6f, 5.65f, 14.6f, 5.85f)
    curveTo(16.3f, 6.05f, 17.5f, 6.65f, 17.4f, 7.75f); curveTo(17.3f, 8.75f, 16.6f, 9.15f, 15.6f, 9.15f); close()
}

object GcIcons {
    /**
     * The cairn mark (design v3 §6, graft 6): three balanced stones. Static identity, never state. Outline (1.6) = the
     * Vandaag tab not selected; [CairnFilled] = selected, the sidebar brand and the widget frame.
     */
    val Cairn: ImageVector = icon("Cairn") { cairnStones() }

    val CairnFilled: ImageVector =
        ImageVector.Builder(name = "CairnFilled", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .path(fill = SolidColor(Color.Black), pathBuilder = { cairnStones() })
            .build()

    /**
     * The OpenCoach brand mark (ADR 0039, docs/design/brand/opencoach-mark.svg, 100 grid): the open ring with the forward-cut
     * terminal. The two path strings are copied from the master SVG. Solid, tinted by the caller (`accentText` in the UI, never volt on light).
     */
    val OpenCoachMark: ImageVector =
        ImageVector.Builder(name = "OpenCoachMark", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 100f, viewportHeight = 100f)
            .addPath(pathData = addPathNodes(OPEN_COACH_RING), fill = SolidColor(Color.Black))
            .addPath(pathData = addPathNodes(OPEN_COACH_TIP), fill = SolidColor(Color.Black))
            .build()

    /** The ring of the mark (the first master path) and its arrow tip (the second): the single source of the geometry, also of the login's entry animation (docs/design/brand/login.md). */
    const val OPEN_COACH_RING = "M64 2L40 26A26 26 0 1 0 74.85 57.65L97.65 34.85A50 50 0 1 1 64 2Z"
    const val OPEN_COACH_TIP = "M78.02 0H100V20.48L76 44.48V21H57.02Z"

    /** Coach (ADR 0024 §4.2, the second tab): a speech bubble with two lines, as the shell's `bubble.left.and.text.bubble.right`. */
    val Coach: ImageVector = icon("Coach") {
        moveTo(4.5f, 5f); lineTo(19.5f, 5f); lineTo(19.5f, 16f); lineTo(11f, 16f); lineTo(7f, 19.5f); lineTo(7f, 16f); lineTo(4.5f, 16f); close()
        moveTo(8f, 9f); lineTo(16f, 9f)
        moveTo(8f, 12.2f); lineTo(13f, 12.2f)
    }

    /** Verloop: a line over time on two axes. */
    val Trend: ImageVector = icon("Trend") {
        moveTo(3.5f, 4f); lineTo(3.5f, 20f); lineTo(20.5f, 20f)
        moveTo(6.5f, 15.5f); lineTo(10.5f, 10.5f); lineTo(13.5f, 13f); lineTo(19f, 6.5f)
    }

    /** Dagen: a calendar page. */
    val Days: ImageVector = icon("Days") {
        moveTo(5f, 5.5f); lineTo(19f, 5.5f); lineTo(19f, 20f); lineTo(5f, 20f); close()
        moveTo(5f, 10f); lineTo(19f, 10f)
        moveTo(9f, 3.5f); lineTo(9f, 7f)
        moveTo(15f, 3.5f); lineTo(15f, 7f)
        moveTo(8.5f, 14f); lineTo(9.5f, 14f)
        moveTo(11.5f, 14f); lineTo(12.5f, 14f)
        moveTo(14.5f, 14f); lineTo(15.5f, 14f)
    }

    /** Energie (ADR 0034 section 1.3): a line that dips and ends in a dot (the day's curve with "now"). */
    val Energy: ImageVector = icon("Energy") {
        moveTo(3.5f, 8f); curveTo(7f, 7f, 9f, 8f, 11f, 12.5f); curveTo(12.8f, 16.5f, 15f, 17f, 17f, 15.5f)
        moveTo(20.5f, 14.2f); arcTo(1.5f, 1.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 17.5f, y1 = 14.2f)
        arcTo(1.5f, 1.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 20.5f, y1 = 14.2f)
    }

    /** Trainingen: a heart-rate trace. */
    val Workouts: ImageVector = icon("Workouts") {
        moveTo(2.5f, 12f); lineTo(7f, 12f); lineTo(9f, 7f); lineTo(12f, 17.5f); lineTo(14.5f, 9.5f); lineTo(16f, 12f); lineTo(21.5f, 12f)
    }

    /** A planned sport session (v5 §5 plan chip; the mock's ball): a circle, a cross and two seams. */
    val Sport: ImageVector = icon("Sport") {
        moveTo(21f, 12f); arcTo(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 3f, y1 = 12f)
        arcTo(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 21f, y1 = 12f)
        moveTo(3f, 12f); lineTo(21f, 12f); moveTo(12f, 3f); lineTo(12f, 21f)
        moveTo(5.6f, 5.6f); curveTo(8.6f, 8.2f, 8.6f, 15.8f, 5.6f, 18.4f)
        moveTo(18.4f, 5.6f); curveTo(15.4f, 8.2f, 15.4f, 15.8f, 18.4f, 18.4f)
    }

    /** Eten (redesign R1, the second tab): a fork and a knife, as the shell's `fork.knife`. */
    val Food: ImageVector = icon("Food") {
        moveTo(7f, 3.5f); lineTo(7f, 20.5f)
        moveTo(4.5f, 3.5f); lineTo(4.5f, 8.5f); arcTo(2.5f, 2.5f, 0f, isMoreThanHalf = false, isPositiveArc = false, x1 = 9.5f, y1 = 8.5f); lineTo(9.5f, 3.5f)
        moveTo(17f, 20.5f); lineTo(17f, 3.5f); curveTo(14.5f, 5f, 14f, 9f, 14f, 13f); lineTo(17f, 13f)
    }

    /** Dagboek: a page with lines. */
    val Journal: ImageVector = icon("Journal") {
        moveTo(6f, 3.5f); lineTo(18f, 3.5f); lineTo(18f, 20.5f); lineTo(6f, 20.5f); close()
        moveTo(9f, 8f); lineTo(15f, 8f)
        moveTo(9f, 11.5f); lineTo(15f, 11.5f)
        moveTo(9f, 15f); lineTo(13f, 15f)
    }

    /** Instellingen: two sliders. */
    val Settings: ImageVector = icon("Settings") {
        moveTo(4f, 8f); lineTo(20f, 8f)
        moveTo(4f, 16f); lineTo(20f, 16f)
        moveTo(9.5f, 8f); arcTo(2f, 2f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 9.5f, y1 = 7.99f)
        moveTo(16.5f, 16f); arcTo(2f, 2f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 16.5f, y1 = 15.99f)
    }

    val ChevronRight: ImageVector = icon("ChevronRight") { moveTo(9.5f, 6f); lineTo(15.5f, 12f); lineTo(9.5f, 18f) }
    val ChevronLeft: ImageVector = icon("ChevronLeft") { moveTo(14.5f, 6f); lineTo(8.5f, 12f); lineTo(14.5f, 18f) }

    /** Disclosure: closed (⌄) and open (⌃). */
    val ChevronDown: ImageVector = icon("ChevronDown") { moveTo(6f, 9.5f); lineTo(12f, 15.5f); lineTo(18f, 9.5f) }
    val ChevronUp: ImageVector = icon("ChevronUp") { moveTo(6f, 14.5f); lineTo(12f, 8.5f); lineTo(18f, 14.5f) }

    /** In-content glyphs of the shared components (a selected chip or segment, a stepper, a search field). */
    val Check: ImageVector = icon("Check") { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) }
    val Plus: ImageVector = icon("Plus") { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) }
    val Minus: ImageVector = icon("Minus") { moveTo(5f, 12f); lineTo(19f, 12f) }
    val Search: ImageVector = icon("Search") {
        moveTo(10.5f, 4.5f); arcTo(6f, 6f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 10.5f, y1 = 16.5f)
        arcTo(6f, 6f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 10.5f, y1 = 4.5f)
        moveTo(15f, 15f); lineTo(20f, 20f)
    }

    /** A camera (the Eten day's "Foto" button): body with a top bump and a lens ring. */
    val Camera: ImageVector = icon("Camera") {
        moveTo(4f, 8.5f); lineTo(7.5f, 8.5f); lineTo(9f, 6f); lineTo(15f, 6f); lineTo(16.5f, 8.5f); lineTo(20f, 8.5f)
        lineTo(20f, 18f); lineTo(4f, 18f); close()
        moveTo(15f, 13f); arcTo(3f, 3f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 15f, y1 = 12.99f)
    }

    /** The barcode in a viewfinder (the scan button of the food search, ADR 0022 food.md 4.4; own line icon, no SF Symbol). */
    val Scan: ImageVector = icon("Scan") {
        moveTo(4f, 8.5f); lineTo(4f, 5f); lineTo(7.5f, 5f)
        moveTo(16.5f, 5f); lineTo(20f, 5f); lineTo(20f, 8.5f)
        moveTo(20f, 15.5f); lineTo(20f, 19f); lineTo(16.5f, 19f)
        moveTo(7.5f, 19f); lineTo(4f, 19f); lineTo(4f, 15.5f)
        moveTo(8f, 9f); lineTo(8f, 15f)
        moveTo(11f, 9f); lineTo(11f, 15f)
        moveTo(14f, 9f); lineTo(14f, 15f)
        moveTo(16.5f, 9f); lineTo(16.5f, 15f)
    }
}
