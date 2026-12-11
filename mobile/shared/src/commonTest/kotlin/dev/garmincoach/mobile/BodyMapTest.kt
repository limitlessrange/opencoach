package dev.garmincoach.mobile

import dev.garmincoach.mobile.body.BodyMap
import dev.garmincoach.mobile.body.BodySide
import dev.garmincoach.mobile.body.BodyView
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.text.BodyParts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The body map model: catalogue, outlines, zoom windows and the hit test. */
class BodyMapTest {
    @Test
    fun `the catalogue has 70 parts and every part is drawn and named`() {
        assertEquals(70, BodyMap.parts.size)
        assertEquals(BodyMap.parts.map { it.id }.toSet(), BodyMap.shapes.map { it.id }.toSet())
        Lang.entries.forEach { lang -> BodyMap.parts.forEach { assertNotNull(BodyParts.name(it.id, lang), "${it.id} in $lang") } }
    }

    @Test
    fun `zoom windows are the 10 regions per view and together hold every part`() {
        assertEquals(BodyMap.regions.toSet(), BodyMap.zoomRegions.map { it.region }.toSet())
        assertEquals(BodyMap.parts.map { it.id }.toSet(), BodyMap.zoomRegions.flatMap { it.parts }.toSet())
        assertNull(BodyMap.zoomRegions.firstOrNull { it.region == "chest-core" && it.view == BodyView.BACK })
        val knees = BodyMap.zoomRegion("front-knees")
        assertEquals(listOf("knee-right", "knee-left"), knees?.parts)
    }

    @Test
    fun `a part prefers the window in the view it was tapped in`() {
        assertEquals("front-lower-legs", BodyMap.zoomRegionFor("gastrocnemius-left", BodyView.FRONT)?.key)
        assertEquals("back-lower-legs", BodyMap.zoomRegionFor("gastrocnemius-left", BodyView.BACK)?.key)
        assertEquals("back-back", BodyMap.zoomRegionFor("lower-back")?.key)
    }

    @Test
    fun `a tap in the middle of an outline hits that part outside the figure hits nothing`() {
        BodyMap.shapes.filter { it.id == "knee-left" || it.id == "abs" || it.id == "glute-max-right" }.forEach { s ->
            val cx = s.box.x + s.box.w / 2
            val cy = s.box.y + s.box.h / 2
            assertEquals(s.id, BodyMap.hit(s.view, cx, cy), s.id)
        }
        assertNull(BodyMap.hit(BodyView.FRONT, -4f, 2f))
        assertNull(BodyMap.nearest(BodyView.FRONT, -4f, 2f, slop = 5f))
    }

    @Test
    fun `the anatomical left sits on the viewer's right from the front and on the left from the back`() {
        val front = BodyMap.shapes.first { it.id == "knee-left" && it.view == BodyView.FRONT }
        assertTrue(front.box.x > 100f)
        val back = BodyMap.shapes.first { it.id == "glute-max-left" && it.view == BodyView.BACK }
        assertTrue(back.box.x + back.box.w <= 101f)
        assertEquals(BodySide.LEFT, BodyMap.part("knee-left")?.side)
    }

    @Test
    fun `a near miss on the overview still finds the closest part`() {
        val knee = BodyMap.shapes.first { it.id == "knee-left" && it.view == BodyView.FRONT }
        assertEquals("knee-left", BodyMap.nearest(BodyView.FRONT, knee.box.x + knee.box.w + 1f, knee.box.y + knee.box.h / 2, slop = 4f, within = listOf("knee-left", "knee-right")))
    }
}
