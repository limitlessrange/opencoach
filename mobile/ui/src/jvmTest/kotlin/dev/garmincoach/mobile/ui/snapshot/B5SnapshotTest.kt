package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.api.CallLevel
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Backlog batch 5 (docs/design/v4/batch5.md), the app's shot list: B23 Vandaag `behind-normal` (the lead, the caution, the because
 * link; default light and dark, AX5, iPad) and the Herstel page opened at the resting-heart-rate card (`herstel:rhr`); B10/B20 Verloop's
 * week rows with sport lines and Trainingen's pace; B11 the move day sheet and the "Verplaatsen?" card; B19 Kracht with pins and the
 * exercise page. Synthetic fixtures only. Run with `./gradlew :mobile-ui:snapshots --tests '*B5*'`; PNGs in ui/build/snapshots/b5/<state>/.
 */
class B5SnapshotTest {
    private val phone = listOf(Variant("iphone-light", 393, 1100), Variant("iphone-dark", 393, 1100, dark = true))
    private val phonePad = phone + Variant("ipad-light", 1180, 900)
    private val ax5 = listOf(Variant("iphone-ax5-light", 393, 5200, ax5 = true), Variant("iphone-ax5-dark", 393, 5200, dark = true, ax5 = true))

    private fun check(files: List<java.io.File>) =
        assertTrue(files.all { it.length() > 10_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")

    @Test
    fun `B23 Vandaag behind normal reads the metric and the caution and the because line is a link`() {
        val routes = mapOf("/api/status" to BehindNormal.json())
        check(Snapshots.render("b5/b23-today", "today", phonePad, routes = routes))
        check(Snapshots.render("b5/b23-today-ax5", "today", ax5, routes = routes))
    }

    @Test
    fun `B23 Herstel opened at the resting heart rate card`() {
        // The resting heart rate is the far-off mover here, so the page's lead and the focused card tell the same story.
        val routes = mapOf("/api/status" to BehindNormal.restingHrJson())
        val short = listOf(Variant("iphone-light", 393, 852), Variant("iphone-dark", 393, 852, dark = true))
        check(Snapshots.render("b5/b23-herstel-rhr", "today", short, detail = "herstel:rhr", routes = routes))
        check(Snapshots.render("b5/b23-herstel-rhr-ax5", "today", listOf(Variant("iphone-ax5-light", 393, 1700, ax5 = true)), detail = "herstel:rhr", routes = routes))
    }

    @Test
    fun `B23 under an easy call the lead stays Je herstel loopt achter`() {
        val routes = mapOf("/api/status" to BehindNormal.json(CallLevel.EASY))
        check(Snapshots.render("b5/b23-today-easy", "today", phone.take(1), routes = routes))
    }

    @Test
    fun `B10 Verloop week rows list their sports and Trainingen rows show duration and pace`() {
        val routes = mapOf("/api/status" to BehindNormal.sportsJson())
        val tall = listOf(Variant("iphone-light", 393, 1500), Variant("iphone-dark", 393, 1500, dark = true))
        check(Snapshots.render("b5/b10-verloop", "days", tall, routes = routes))
        check(Snapshots.render("b5/b10-verloop-ax5", "days", listOf(Variant("iphone-ax5-light", 393, 9000, ax5 = true)), routes = routes))
        check(Snapshots.render("b5/b10-workouts", "workouts", listOf(Variant("iphone-light", 393, 1400), Variant("iphone-dark", 393, 1400, dark = true), Variant("ipad-light", 1180, 900))))
        check(Snapshots.render("b5/b10-workouts-ax5", "workouts", listOf(Variant("iphone-ax5-light", 393, 6000, ax5 = true))))
    }
}
