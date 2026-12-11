package dev.garmincoach.mobile.body

import kotlin.math.max
import kotlin.math.min

enum class BodyView { FRONT, BACK }

enum class BodySide { LEFT, RIGHT }

/** A rectangle in drawing units. */
data class BodyBox(val x: Float, val y: Float, val w: Float, val h: Float) {
    val right: Float get() = x + w
    val bottom: Float get() = y + h
    fun contains(px: Float, py: Float): Boolean = px in x..right && py in y..bottom
    fun padded(p: Float): BodyBox = BodyBox(x - p, y - p, w + 2 * p, h + 2 * p)

    companion object {
        fun union(boxes: List<BodyBox>): BodyBox {
            val x = boxes.minOf { it.x }
            val y = boxes.minOf { it.y }
            return BodyBox(x, y, boxes.maxOf { it.right } - x, boxes.maxOf { it.bottom } - y)
        }
    }
}

/** One catalogue part (ADR 0009): id, region, the view it is listed under, and its side (null = centred). */
data class BodyPart(val id: String, val region: String, val view: BodyView, val side: BodySide?)

/** One drawn outline of a part in one view (some parts show in both views, two parts have two outlines). */
data class BodyShape(val id: String, val view: BodyView, val d: String, val fibres: List<String>, val box: BodyBox)

/** A zoom window: one ADR 0009 region in one view, with the parts drawn there and the box to zoom to. */
data class ZoomRegion(val region: String, val view: BodyView, val parts: List<String>, val box: BodyBox) {
    val key: String get() = "${view.name.lowercase()}-$region"
}

/**
 * The body map model (ADR 0009, design v2 BodyMap): the 70-part catalogue, the drawn outlines per view, the zoom
 * windows (the 10 regions, per view) and the hit test. Pure geometry, no Compose: the UI draws [BodyShape.d] and asks
 * here which part a tap landed on.
 */
object BodyMap {
    /** The figure's viewBox: x from -6, 212 wide, 444 high. */
    const val VIEW_X = -6f
    const val VIEW_W = 212f
    const val VIEW_H = 444f
    private const val ZOOM_PAD = 6f

    val silhouette: String get() = BodyData.silhouette
    val head: String get() = BodyData.head
    val hands: List<String> get() = BodyData.hands
    val shapes: List<BodyShape> get() = BodyData.shapes
    val parts: List<BodyPart> get() = BodyData.parts
    val regions: List<String> get() = BodyData.regions

    private val byId: Map<String, BodyPart> by lazy { BodyData.parts.associateBy { it.id } }

    fun part(id: String): BodyPart? = byId[id]

    fun shapes(view: BodyView): List<BodyShape> = BodyData.shapes.filter { it.view == view }

    /** The zoom windows, front first, regions head to toe; a region without outlines in a view has no window there. */
    val zoomRegions: List<ZoomRegion> by lazy {
        BodyView.entries.flatMap { view ->
            BodyData.regions.mapNotNull { region ->
                val shapes = shapes(view).filter { byId[it.id]?.region == region }
                if (shapes.isEmpty()) null
                else ZoomRegion(region, view, shapes.map { it.id }.distinct(), BodyBox.union(shapes.map { it.box }).padded(ZOOM_PAD))
            }
        }
    }

    fun zoomRegion(key: String): ZoomRegion? = zoomRegions.firstOrNull { it.key == key }

    /** The window for a part, preferring [view] (the calf shows from the front and the back). */
    fun zoomRegionFor(partId: String, view: BodyView? = null): ZoomRegion? =
        zoomRegions.firstOrNull { it.view == view && partId in it.parts } ?: zoomRegions.firstOrNull { partId in it.parts }

    private val polygons: Map<BodyShape, List<FloatArray>> by lazy { BodyData.shapes.associateWith { SvgPath.polygons(it.d) } }

    /** The part under ([x], [y]) in drawing units: the topmost outline that contains the point, or null. */
    fun hit(view: BodyView, x: Float, y: Float, within: Collection<String>? = null): String? =
        shapes(view).lastOrNull { s ->
            (within == null || s.id in within) && s.box.contains(x, y) && polygons.getValue(s).any { SvgPath.inside(it, x, y) }
        }?.id

    /**
     * The part for a finger: an exact hit, else the outline whose box centre is nearest within [slop] units (a finger
     * covers several units on the overview figure).
     */
    fun nearest(view: BodyView, x: Float, y: Float, slop: Float, within: Collection<String>? = null): String? {
        hit(view, x, y, within)?.let { return it }
        var best: String? = null
        var bestDistance = Float.MAX_VALUE
        shapes(view).filter { within == null || it.id in within }.forEach { s ->
            val dx = max(0f, max(s.box.x - x, x - s.box.right))
            val dy = max(0f, max(s.box.y - y, y - s.box.bottom))
            val distance = dx * dx + dy * dy
            if (distance <= slop * slop && distance < bestDistance) {
                bestDistance = distance
                best = s.id
            }
        }
        return best
    }

    /** The scale that fits [box] into a [width] × [height] window. */
    fun fit(box: BodyBox, width: Float, height: Float): Float = min(width / box.w, height / box.h)
}

/** Minimal SVG path reading for the body outlines: absolute M, L, C and Z, flattened into polygons for hit tests. */
internal object SvgPath {
    private val TOKEN = Regex("""[MLCZmlcz]|-?\d*\.?\d+(?:e-?\d+)?""")

    /** One polygon per subpath, as x0, y0, x1, y1, ... (each cubic sampled at [steps] points). */
    fun polygons(d: String, steps: Int = 8): List<FloatArray> {
        val tokens = TOKEN.findAll(d).map { it.value }.toList()
        val out = mutableListOf<FloatArray>()
        val current = mutableListOf<Float>()
        var i = 0
        var cmd = 'M'
        var x = 0f
        var y = 0f
        fun num(): Float = tokens[i++].toFloat()
        fun flush() {
            if (current.size >= 6) out += current.toFloatArray()
            current.clear()
        }
        while (i < tokens.size) {
            val t = tokens[i]
            if (t.length == 1 && t[0].isLetter()) {
                cmd = t[0].uppercaseChar()
                i++
                if (cmd == 'Z') {
                    flush()
                    continue
                }
            }
            when (cmd) {
                'M' -> {
                    flush(); x = num(); y = num(); current += x; current += y; cmd = 'L'
                }
                'L' -> {
                    x = num(); y = num(); current += x; current += y
                }
                'C' -> {
                    val x1 = num(); val y1 = num(); val x2 = num(); val y2 = num(); val x3 = num(); val y3 = num()
                    for (s in 1..steps) {
                        val tt = s.toFloat() / steps
                        val u = 1 - tt
                        current += u * u * u * x + 3 * u * u * tt * x1 + 3 * u * tt * tt * x2 + tt * tt * tt * x3
                        current += u * u * u * y + 3 * u * u * tt * y1 + 3 * u * tt * tt * y2 + tt * tt * tt * y3
                    }
                    x = x3; y = y3
                }
                else -> i++
            }
        }
        flush()
        return out
    }

    /** Even-odd point-in-polygon test. */
    fun inside(poly: FloatArray, px: Float, py: Float): Boolean {
        var c = false
        val n = poly.size / 2
        var j = n - 1
        for (k in 0 until n) {
            val xi = poly[2 * k]; val yi = poly[2 * k + 1]; val xj = poly[2 * j]; val yj = poly[2 * j + 1]
            if ((yi > py) != (yj > py) && px < (xj - xi) * (py - yi) / (yj - yi) + xi) c = !c
            j = k
        }
        return c
    }
}
