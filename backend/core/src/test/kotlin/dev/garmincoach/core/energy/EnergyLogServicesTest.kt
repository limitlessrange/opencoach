package dev.garmincoach.core.energy

import dev.garmincoach.core.TEST_USER
import dev.garmincoach.core.model.UserId
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** ADR 0034 sections 4 and 5 (batch E4): moments, own categories and the fatigue check, over in-memory fakes. */
class EnergyLogServicesTest {
    private val world = EnergyLogWorld()
    private val u = TEST_USER
    private val other = UserId(TEST_USER.value + 1)

    private fun fieldOf(block: () -> Unit): String? = try {
        block()
        null
    } catch (e: InvalidMomentException) {
        e.field
    }

    // ------------------------------------------------------------------------------------------------ moments

    @Test
    fun `a moment is accepted for today and yesterday only`() {
        // now is 2026-12-07 10:00Z, zone UTC
        world.moments.save(u, UUID.randomUUID(), world.momentInput(at = "2026-12-07T08:00:00Z"))
        world.moments.save(u, UUID.randomUUID(), world.momentInput(at = "2026-12-06T00:00:00Z"))
        assertThat(world.momentRepo.all(u).map { it.localDate }).containsExactlyInAnyOrder(LocalDate.parse("2026-12-07"), LocalDate.parse("2026-12-06"))

        assertThat(fieldOf { world.moments.save(u, UUID.randomUUID(), world.momentInput(at = "2026-12-05T23:59:59Z")) }).isEqualTo("at")
        assertThat(world.momentRepo.all(u)).hasSize(2)
    }

    @Test
    fun `a moment local date follows the sync zone`() {
        // 2026-12-07 23:30Z is already 8 December 00:30 in Amsterdam, so "today" there is the 8th and "yesterday" the 7th (in UTC it is still the 7th).
        val amsterdam = EnergyLogWorld(now = Instant.parse("2026-12-07T23:30:00Z"), zone = ZoneId.of("Europe/Amsterdam"))
        val stored = amsterdam.moments.save(u, UUID.randomUUID(), amsterdam.momentInput(at = "2026-12-07T23:10:00Z"))
        assertThat(stored.localDate).describedAs("23:10Z is 00:10 on the 8th").isEqualTo(LocalDate.parse("2026-12-08"))
        val yesterday = amsterdam.moments.save(u, UUID.randomUUID(), amsterdam.momentInput(at = "2026-12-06T23:30:00Z"))
        assertThat(yesterday.localDate).describedAs("23:30Z on the 6th is 00:30 on the 7th: yesterday there").isEqualTo(LocalDate.parse("2026-12-07"))
        assertThat(fieldOf { amsterdam.moments.save(u, UUID.randomUUID(), amsterdam.momentInput(at = "2026-12-06T22:30:00Z")) })
            .describedAs("22:30Z on the 6th is 23:30 on the 6th: two days back, though it is within 48 hours of now").isEqualTo("at")
        // The same instant in UTC is the 6th = yesterday of the 7th, so a UTC world accepts what Amsterdam refuses: the zone, not the instant, decides.
        val utc = EnergyLogWorld(now = Instant.parse("2026-12-07T23:30:00Z"))
        assertThat(utc.moments.save(u, UUID.randomUUID(), utc.momentInput(at = "2026-12-06T22:30:00Z")).localDate).isEqualTo(LocalDate.parse("2026-12-06"))
    }

    @Test
    fun `a moment in the future beyond five minutes is refused`() {
        world.moments.save(u, UUID.randomUUID(), world.momentInput(at = "2026-12-07T10:05:00Z"))
        assertThat(fieldOf { world.moments.save(u, UUID.randomUUID(), world.momentInput(at = "2026-12-07T10:05:01Z")) }).isEqualTo("at")
        assertThat(world.momentRepo.all(u)).hasSize(1)
    }

    @Test
    fun `a moment has exactly one category`() {
        val own = world.ownCategory()
        assertThat(fieldOf { world.moments.save(u, UUID.randomUUID(), world.momentInput(category = "VISIT", ownCategory = own.id)) }).isEqualTo("category")
        assertThat(fieldOf { world.moments.save(u, UUID.randomUUID(), world.momentInput(category = null, ownCategory = null)) }).isEqualTo("category")
        assertThat(fieldOf { world.moments.save(u, UUID.randomUUID(), world.momentInput(category = "SWIMMING")) }).isEqualTo("category")
        assertThat(fieldOf { world.moments.save(u, UUID.randomUUID(), world.momentInput(category = null, ownCategory = "3")) }).isEqualTo("ownCategory")
        assertThat(world.momentRepo.all(u)).isEmpty()

        val fixed = world.moments.save(u, UUID.randomUUID(), world.momentInput(category = "REST"))
        val ownMoment = world.moments.save(u, UUID.randomUUID(), world.momentInput(category = null, ownCategory = own.id))
        assertThat(fixed.category).isEqualTo(FixedCategory.REST)
        assertThat(fixed.ownCategory).isNull()
        assertThat(ownMoment.ownCategory).isEqualTo(own.id)
        assertThat(ownMoment.category).isNull()
    }

    @Test
    fun `minutes are optional and inside 1 to 600`() {
        assertThat(world.moments.save(u, UUID.randomUUID(), world.momentInput(minutes = null)).minutes).isNull()
        assertThat(world.moments.save(u, UUID.randomUUID(), world.momentInput(minutes = 1)).minutes).isEqualTo(1)
        assertThat(world.moments.save(u, UUID.randomUUID(), world.momentInput(minutes = 600)).minutes).isEqualTo(600)
        for (bad in listOf<Any>(0, 601, -5, "30", 1.5)) {
            assertThat(fieldOf { world.moments.save(u, UUID.randomUUID(), world.momentInput(minutes = bad)) }).describedAs("minutes $bad").isEqualTo("minutes")
        }
    }

    @Test
    fun `at must be an instant`() {
        for (bad in listOf<Any?>(null, "yesterday", 12345, "2026-12-07")) {
            assertThat(fieldOf { world.moments.save(u, UUID.randomUUID(), world.momentInput(at = bad)) }).describedAs("at $bad").isEqualTo("at")
        }
    }

    @Test
    fun `putting the same moment id again changes the one moment`() {
        val id = UUID.randomUUID()
        world.moments.save(u, id, world.momentInput(minutes = 20))
        world.moments.save(u, id, world.momentInput(minutes = 45, at = "2026-12-07T09:45:00Z"))

        assertThat(world.momentRepo.all(u).map { it.minutes }).containsExactly(45)
    }

    @Test
    fun `an own category of nobody or of another person is refused with ownCategory`() {
        world.settings.acceptConsent(other, EnergyConsent.CURRENT_VERSION)
        val foreign = world.categories.create(other, CategoryInput("Geheim", "STAR"))
        assertThat(fieldOf { world.moments.save(u, UUID.randomUUID(), world.momentInput(category = null, ownCategory = foreign.id)) }).isEqualTo("ownCategory")
        assertThat(fieldOf { world.moments.save(u, UUID.randomUUID(), world.momentInput(category = null, ownCategory = 999)) }).isEqualTo("ownCategory")
        assertThat(world.momentRepo.all(u)).isEmpty()
    }

    @Test
    fun `an archived own category is refused for new moments but kept on the moment that already uses it`() {
        val own = world.ownCategory()
        val used = UUID.randomUUID()
        world.moments.save(u, used, world.momentInput(category = null, ownCategory = own.id))
        world.categories.delete(u, own.id) // moments use it: archived
        assertThat(world.categoryRepo.find(u, own.id)?.archived).isTrue()

        assertThat(fieldOf { world.moments.save(u, UUID.randomUUID(), world.momentInput(category = null, ownCategory = own.id)) }).isEqualTo("ownCategory")
        assertThat(world.momentRepo.all(u)).hasSize(1)

        // editing the time of the old moment is not "new": it stays on its category
        val edited = world.moments.save(u, used, world.momentInput(category = null, ownCategory = own.id, at = "2026-12-07T09:00:00Z"))
        assertThat(edited.ownCategory).isEqualTo(own.id)
        // but the same edit moved onto the archived category from another moment is a new use
        val other = UUID.randomUUID()
        world.moments.save(u, other, world.momentInput(category = "NAP"))
        assertThat(fieldOf { world.moments.save(u, other, world.momentInput(category = null, ownCategory = own.id)) }).isEqualTo("ownCategory")
    }

    @Test
    fun `deleting a moment works also when there is none`() {
        val id = UUID.randomUUID()
        world.moments.save(u, id, world.momentInput())
        world.moments.delete(u, id)
        world.moments.delete(u, id)
        world.moments.delete(u, UUID.randomUUID())
        assertThat(world.momentRepo.all(u)).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ own categories

    @Test
    fun `the sixth own category is refused`() {
        repeat(5) { world.ownCategory("Eigen $it") }
        assertThatThrownBy { world.ownCategory("Zesde") }.isInstanceOf(CategoryLimitException::class.java)
        assertThat(world.categories.list(u).own).hasSize(5)
    }

    @Test
    fun `an archived own category does not count towards the limit`() {
        val first = world.ownCategory("Een")
        world.moments.save(u, UUID.randomUUID(), world.momentInput(category = null, ownCategory = first.id))
        repeat(4) { world.ownCategory("Eigen $it") }
        world.categories.delete(u, first.id)

        assertThat(world.ownCategory("Nieuw").name).isEqualTo("Nieuw")
        assertThat(world.categories.list(u).own).hasSize(5)
    }

    @Test
    fun `a used own category is archived, an unused one deleted`() {
        val used = world.ownCategory("Gebruikt")
        val unused = world.ownCategory("Ongebruikt")
        world.moments.save(u, UUID.randomUUID(), world.momentInput(category = null, ownCategory = used.id))

        world.categories.delete(u, used.id)
        world.categories.delete(u, unused.id)

        assertThat(world.categoryRepo.find(u, used.id)?.archived).describedAs("kept for the old moment, hidden").isTrue()
        assertThat(world.categoryRepo.find(u, unused.id)).describedAs("deleted").isNull()
        assertThat(world.categories.list(u).own).describedAs("hidden from the grid").isEmpty()
    }

    @Test
    fun `an archived category whose moments are gone is deleted by the next delete`() {
        val own = world.ownCategory()
        val momentId = UUID.randomUUID()
        world.moments.save(u, momentId, world.momentInput(category = null, ownCategory = own.id))
        world.categories.delete(u, own.id)
        world.moments.delete(u, momentId)

        world.categories.delete(u, own.id)

        assertThat(world.categoryRepo.find(u, own.id)).isNull()
    }

    @Test
    fun `own category names are trimmed, 1 to 24 characters, without control characters`() {
        assertThat(world.categories.create(u, CategoryInput("  Wandelen  ", "WALK")).name).isEqualTo("Wandelen")
        assertThat(world.categories.create(u, CategoryInput("a".repeat(24), "WALK")).name).hasSize(24)
        for (bad in listOf<Any?>("", "   ", "a".repeat(25), "bad\nname", "tab\tname", null, 12)) {
            assertThatThrownBy { world.categories.create(u, CategoryInput(bad, "WALK")) }
                .describedAs("name $bad").isInstanceOfSatisfying(InvalidCategoryException::class.java) { assertThat(it.field).isEqualTo("name") }
        }
        for (bad in listOf<Any?>("walk", "SHIP", null, 3)) {
            assertThatThrownBy { world.categories.create(u, CategoryInput("Ok", bad)) }
                .describedAs("icon $bad").isInstanceOfSatisfying(InvalidCategoryException::class.java) { assertThat(it.field).isEqualTo("icon") }
        }
        assertThat(world.categories.list(u).own).hasSize(2)
    }

    @Test
    fun `own category names are unique case-insensitively among active ones, an archived name is free again`() {
        val first = world.ownCategory("Wandelen")
        assertThatThrownBy { world.categories.create(u, CategoryInput("WANDELEN", "STAR")) }.isInstanceOf(CategoryExistsException::class.java)
        world.ownCategory("Fietsen")
        assertThatThrownBy { world.categories.update(u, first.id, CategoryInput("fietsen", "WALK")) }.isInstanceOf(CategoryExistsException::class.java)
        assertThat(world.categories.update(u, first.id, CategoryInput("WANDELEN", "HOUSE")).icon).describedAs("its own name again").isEqualTo(CategoryIcon.HOUSE)

        world.moments.save(u, UUID.randomUUID(), world.momentInput(category = null, ownCategory = first.id))
        world.categories.delete(u, first.id)
        assertThat(world.ownCategory("wandelen").name).isEqualTo("wandelen")
    }

    @Test
    fun `another person's or an unknown or an archived category is not found for edit and delete`() {
        world.settings.acceptConsent(other, EnergyConsent.CURRENT_VERSION)
        val foreign = world.categories.create(other, CategoryInput("Geheim", "STAR"))
        assertThatThrownBy { world.categories.update(u, foreign.id, CategoryInput("Mijn", "STAR")) }.isInstanceOf(CategoryNotFoundException::class.java)
        assertThatThrownBy { world.categories.delete(u, foreign.id) }.isInstanceOf(CategoryNotFoundException::class.java)
        assertThatThrownBy { world.categories.delete(u, 4242) }.isInstanceOf(CategoryNotFoundException::class.java)
        assertThat(world.categoryRepo.find(other, foreign.id)?.name).describedAs("the other person's row is untouched").isEqualTo("Geheim")

        val own = world.ownCategory()
        world.moments.save(u, UUID.randomUUID(), world.momentInput(category = null, ownCategory = own.id))
        world.categories.delete(u, own.id)
        assertThatThrownBy { world.categories.update(u, own.id, CategoryInput("Terug", "STAR")) }.isInstanceOf(CategoryNotFoundException::class.java)
    }

    @Test
    fun `the categories read lists the six fixed ones and the active own ones oldest first`() {
        val a = world.ownCategory("A")
        val b = world.ownCategory("B")
        val view = world.categories.list(u)
        assertThat(view.fixed.map { it.name }).containsExactly("VISIT", "GROCERIES", "THERAPY", "NAP", "REST", "SCREEN")
        assertThat(view.own.map { it.id }).containsExactly(a.id, b.id)
        assertThat(view.ownMax).isEqualTo(5)
    }

    // ------------------------------------------------------------------------------------------------ the consent gate (EB5)

    @Test
    fun `every write needs the current consent first, before any field is judged`() {
        val none = EnergyLogWorld(consent = false)
        val bad = MomentInput(null, null, null, "x")
        assertThatThrownBy { none.moments.save(u, UUID.randomUUID(), bad) }.isInstanceOf(EnergyConsentRequiredException::class.java)
        assertThatThrownBy { none.moments.delete(u, UUID.randomUUID()) }.isInstanceOf(EnergyConsentRequiredException::class.java)
        assertThatThrownBy { none.categories.create(u, CategoryInput(null, null)) }.isInstanceOf(EnergyConsentRequiredException::class.java)
        assertThatThrownBy { none.categories.update(u, 1, CategoryInput(null, null)) }.isInstanceOf(EnergyConsentRequiredException::class.java)
        assertThatThrownBy { none.categories.delete(u, 1) }.isInstanceOf(EnergyConsentRequiredException::class.java)

        // an outdated consent version is no consent
        none.settingsRepo.rows[u] = StoredEnergySettings("energie-0", Instant.parse("2026-12-01T00:00:00Z"), null, 25, Instant.parse("2026-12-01T00:00:00Z"))
        assertThatThrownBy { none.moments.save(u, UUID.randomUUID(), none.momentInput()) }.isInstanceOf(EnergyConsentRequiredException::class.java)
        assertThat(none.momentRepo.all(u)).isEmpty()
    }

    @Test
    fun `reading the categories needs no consent`() {
        assertThat(EnergyLogWorld(consent = false).categories.list(u).own).isEmpty()
    }

    // ------------------------------------------------------------------------------------------------ privacy (section 2.4)

    @Test
    fun `no value of the log appears in a toString`() {
        val own = world.ownCategory("Geheimnaam")
        val moment = world.moments.save(u, UUID.randomUUID(), world.momentInput(category = null, ownCategory = own.id, minutes = 77))
        val check = FatigueCheck(LocalDate.parse("2026-12-07"), 5, true, Instant.parse("2026-12-07T10:00:00Z"))
        val texts = listOf(
            own.toString(), world.categories.list(u).toString(), moment.toString(), check.toString(),
            CategoryInput("Geheimnaam", "WALK").toString(), MomentInput("VISIT", null, "2026-12-07T09:30:00Z", 77).toString(),
            InvalidCategoryException("name").message, InvalidMomentException("at").message,
        )
        for (text in texts) assertThat(text).doesNotContain("Geheimnaam", "77", "VISIT", "WALK", "2026-12-07")
    }
}
