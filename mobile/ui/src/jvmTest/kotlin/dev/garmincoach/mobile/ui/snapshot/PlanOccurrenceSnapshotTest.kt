package dev.garmincoach.mobile.ui.snapshot

import dev.garmincoach.mobile.api.ApiJson
import dev.garmincoach.mobile.api.ItemStatus
import dev.garmincoach.mobile.api.PlanIntensity
import dev.garmincoach.mobile.api.PlannedKind
import dev.garmincoach.mobile.api.PlannedWorkout
import dev.garmincoach.mobile.api.WeekResponse
import dev.garmincoach.mobile.api.WeekView
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * ADR 0025 A15 (one-day changes without a plan): Week with no plan that still lists a fixed session (planned), a skipped fixed session and a
 * one-day extra, and Vandaag's plan block reading the same items. Light, dark and AX5. Synthetic fixtures; PNGs in
 * ui/build/snapshots/plan-occurrence-<state>/. Run with `./gradlew :mobile-ui:snapshots --tests '*PlanOccurrenceSnapshot*'`.
 */
class PlanOccurrenceSnapshotTest {
    private val fixtures = File(System.getProperty("gc.fixtures") ?: "../shared/src/commonTest/fixtures")
    private val accepted: WeekResponse = ApiJson.decodeFromString(WeekResponse.serializer(), File(fixtures, "plan-week-accepted.json").readText())
    private val variants = listOf(
        Variant("iphone-long-light", 393, 1700),
        Variant("iphone-long-dark", 393, 1700, dark = true),
        Variant("iphone-long-ax5", 393, 5200, ax5 = true),
    )

    /** [id] is the server's stable negative id of an item without a plan row (ADR 0025 A17). */
    private fun item(id: Long, start: String, kind: PlannedKind, title: String, minutes: Int, occurrenceId: String, status: ItemStatus = ItemStatus.PLANNED, fixed: Boolean = false) =
        PlannedWorkout(id = id, kind = kind, title = title, intensity = PlanIntensity.NORMAL, start = start, minutes = minutes, status = status, statusManual = status != ItemStatus.PLANNED, fixed = fixed, occurrenceId = occurrenceId)

    private val skippedYoga = item(-29935800, "18:00", PlannedKind.YOGA, "Yoga", 60, "fx:2026-12-01:18:00", ItemStatus.SKIPPED, fixed = true)
    private val extraRun = item(-1000000000007, "16:30", PlannedKind.RUN, "Duurloop", 45, "ov:7")
    private val fixedBasket = item(-29937330, "19:30", PlannedKind.BASKETBALL, "Basketbal", 90, "fx:2026-12-02:19:30", fixed = true)

    /** A week without a plan whose days carry the fixed sessions and the extra (no meals, no proposals). */
    private fun noPlanWeek(vararg onToday: PlannedWorkout, tomorrow: List<PlannedWorkout> = listOf(fixedBasket)): WeekResponse = accepted.copy(
        view = WeekView.NONE, accepted = null, draft = null, proposals = emptyList(),
        acceptedToday = onToday.toList(),
        days = accepted.days.map { d ->
            d.copy(
                meals = emptyList(),
                workouts = when (d.date) {
                    "2026-12-01" -> onToday.toList()
                    "2026-12-02" -> tomorrow
                    else -> emptyList()
                },
            )
        },
    )

    private fun shoot(state: String, tab: String, w: WeekResponse, v: List<Variant> = variants) {
        val files = Snapshots.render("plan-occurrence-$state", tab, v, routes = mapOf("/api/week" to ApiJson.encodeToString(WeekResponse.serializer(), w)))
        assertTrue(files.all { it.length() > 5_000 }, "every snapshot has content: ${files.map { "${it.name}=${it.length()}" }}")
    }

    @Test fun `week without a plan with a planned fixed session`() = shoot("week-fixed", "week", noPlanWeek(tomorrow = listOf(fixedBasket)))
    @Test fun `week without a plan with a skipped fixed session and an extra`() = shoot("week-skipped-extra", "week", noPlanWeek(extraRun, skippedYoga))
    /** A17: an extra shows in every view, also next to a draft that has not been accepted. */
    @Test fun `week draft with an extra`() = shoot(
        "week-draft-extra", "week",
        accepted.copy(
            view = WeekView.DRAFT, accepted = null, proposals = emptyList(), acceptedToday = listOf(extraRun),
            draft = dev.garmincoach.mobile.api.PlanInfo(12, dev.garmincoach.mobile.api.PlanStatus.DRAFT, dev.garmincoach.mobile.api.PlanSource.MODEL, "Twee keer kracht.", "2026-11-29T17:00:02Z"),
            days = accepted.days.map { d -> d.copy(workouts = if (d.date == "2026-12-01") listOf(extraRun) else d.workouts.map { it.copy(status = ItemStatus.PLANNED, activityId = null) }) },
        ),
        listOf(Variant("iphone-long-light", 393, 1900), Variant("iphone-long-dark", 393, 1900, dark = true)),
    )
    @Test fun `Vandaag without a plan reads the occurrence items`() = shoot("today", "today", noPlanWeek(extraRun, skippedYoga), listOf(Variant("iphone-light", 393, 1200), Variant("iphone-dark", 393, 1200, dark = true), Variant("iphone-long-ax5", 393, 3600, ax5 = true)))
}
