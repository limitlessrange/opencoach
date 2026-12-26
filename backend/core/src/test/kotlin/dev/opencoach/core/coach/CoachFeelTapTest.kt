package dev.opencoach.core.coach

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.body.FakeBodyLogRepository
import dev.opencoach.core.bodycoach.DirectTransactions
import dev.opencoach.core.food.FakeFoodRepository
import dev.opencoach.core.food.FakePlannedMeals
import dev.opencoach.core.food.FakeProductSource
import dev.opencoach.core.food.FoodProductService
import dev.opencoach.core.food.FoodService
import dev.opencoach.core.notify.FakeFeels
import dev.opencoach.core.notify.FakeLedger
import dev.opencoach.core.notify.FakeNotificationReads
import dev.opencoach.core.notify.FakeNotificationSettings
import dev.opencoach.core.notify.FakePushDevices
import dev.opencoach.core.notify.FakePushSender
import dev.opencoach.core.notify.FakeTargetLearning
import dev.opencoach.core.notify.FakeWeighInRefresher
import dev.opencoach.core.notify.FakeWeighIns
import dev.opencoach.core.notify.Feel
import dev.opencoach.core.notify.NotificationService
import dev.opencoach.core.notify.NotifyActivity
import dev.opencoach.core.planner.FakeCoachActions
import dev.opencoach.core.planner.FakeRecipes
import dev.opencoach.core.planner.PlannerWorld
import dev.opencoach.core.planner.day
import dev.opencoach.core.planner.instantAt
import dev.opencoach.core.shared.NestedTransaction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** ADR 0025 A24.2: the tap on a FEEL card stores the label through the workout screen's own service, never a note. */
class CoachFeelTapTest {
    private val world = PlannerWorld().also { it.clock.now = instantAt(day(0), "10:00") } // 2026-11-30
    private val feels = FakeFeels()
    private val reads = FakeNotificationReads()
    private val notifications = NotificationService(
        FakeNotificationSettings(), FakePushDevices(), FakeLedger(), feels, reads, FakeWeighIns(), world.profiles, FakeBodyLogRepository(), FakeTargetLearning(),
        FakePushSender(), FakeWeighInRefresher(FakeWeighIns()), DirectTransactions, world.clock, ZoneOffset.UTC,
    )
    private val foodRepo = FakeFoodRepository()
    private val food = FoodService(foodRepo, FakePlannedMeals(), FakeRecipes(emptyList()), FoodProductService(foodRepo, FakeProductSource(), world.clock), world.clock, ZoneOffset.UTC, world.profiles)
    private val actions = FakeCoachActions()
    private val service = CoachActionService(actions, food, world.profiles.changes, world.clock, ZoneOffset.UTC, NestedTransaction { it() }, notifications = notifications)

    private fun activity(id: Long, date: LocalDate) {
        reads.activities.getOrPut(TEST_USER) { mutableListOf() } += NotifyActivity(id, "running", date.atTime(7, 0).toInstant(ZoneOffset.UTC), date, 2520.0, 7000.0)
    }

    private fun tap(payload: FeelPayload): CoachAction {
        val id = actions.insert(TEST_USER, 1, payload, world.clock.now).id
        service.accept(TEST_USER, id)
        return actions.of(TEST_USER).first { it.id == id }
    }

    private fun payload(feel: Feel, id: Long = 7, date: LocalDate = day(0)) = FeelPayload(id, feel, date, "running")

    @Test
    fun `accepting a FEEL card stores the label and keeps a stored note`() {
        activity(7, day(0))
        feels.save(TEST_USER, 7, Feel.HARD, "knie voelde stijf", instantAt(day(0), "09:00"))

        val done = tap(payload(Feel.GOOD))

        assertThat(done).matches { it.status == ActionStatus.DONE && it.errorCode == null }
        assertThat(feels.find(TEST_USER, 7)).matches { it?.feel == Feel.GOOD && it.note == "knie voelde stijf" }
        activity(9, day(0))
        tap(payload(Feel.HARD, id = 9))
        assertThat(feels.find(TEST_USER, 9)).describedAs("no note is ever written").matches { it?.feel == Feel.HARD && it.note == null }
        assertThat(ActionCards.render(done, "nl", day(0)).doneText).isEqualTo("Opgeslagen bij je training.")
    }

    @Test
    fun `a FEEL card tapped after the window closed fails and stores nothing, also when the same label is stored`() {
        activity(7, day(0).minusDays(8))

        val failed = tap(payload(Feel.GOOD, date = day(0).minusDays(8)))

        assertThat(failed).matches { it.status == ActionStatus.FAILED && it.errorCode == "INVALID" }
        assertThat(feels.find(TEST_USER, 7)).isNull()
        assertThat(ActionCards.render(failed, "nl", day(0)).doneText).isEqualTo("Dit lukte niet meer; er is niets veranderd.")

        // The same label is already stored (saved while the window was open): the closed window still decides, not NOTHING_NEW.
        activity(8, day(0).minusDays(8))
        feels.save(TEST_USER, 8, Feel.GOOD, null, instantAt(day(0).minusDays(8), "09:00"))
        val sameLabel = tap(payload(Feel.GOOD, id = 8, date = day(0).minusDays(8)))

        assertThat(sameLabel).matches { it.status == ActionStatus.FAILED && it.errorCode == "INVALID" }
        assertThat(feels.find(TEST_USER, 8)?.updatedAt).isEqualTo(instantAt(day(0).minusDays(8), "09:00"))
    }

    @Test
    fun `a FEEL card for an activity that is gone fails and stores nothing`() {
        val failed = tap(payload(Feel.HARD, id = 99))

        assertThat(failed.status).isEqualTo(ActionStatus.FAILED)
        assertThat(feels.find(TEST_USER, 99)).isNull()
    }

    @Test
    fun `the same label again is nothing new`() {
        activity(7, day(0))
        feels.save(TEST_USER, 7, Feel.GOOD, null, instantAt(day(0), "09:00"))

        val again = tap(payload(Feel.GOOD))

        assertThat(again).matches { it.status == ActionStatus.DONE && it.errorCode == ActionCards.NOTHING_NEW }
        assertThat(ActionCards.render(again, "nl", day(0)).doneText).isEqualTo("Dit stond er al in; er is niets veranderd.")
        assertThat(feels.find(TEST_USER, 7)?.updatedAt).describedAs("not written again").isEqualTo(instantAt(day(0), "09:00"))
    }
}
