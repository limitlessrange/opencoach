package dev.opencoach.core.energy

import dev.opencoach.core.TEST_USER
import dev.opencoach.core.insights.FakeInsightsQueries
import dev.opencoach.core.journal.FakeJournalQueries
import dev.opencoach.core.journal.FakeJournalRepository
import dev.opencoach.core.journal.JournalService
import dev.opencoach.core.journal.MomentKind
import dev.opencoach.core.journal.MomentRules
import dev.opencoach.core.journal.NoMomentException
import dev.opencoach.core.journal.port.StoredBbEvent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.random.Random

/**
 * ADR 0034 section 20.11, EB13: one answer, two places, no copy. Random orders of answer, nothing, undo, delete, label, dismiss and wipe on two devices. The
 * oracle below keeps its own book from the text of section 20.5 and 20.6 and shares nothing with the code: which answers exist, what was put aside, and which
 * diary moments the person acted on.
 */
class EnergyQuestionDiaryPropertyTest {
    private val u = TEST_USER

    /** The world of one run: the services over fakes, 2026-12-07 22:30Z, zone UTC. */
    private class World {
        val energy = EnergyLogWorld(now = Instant.parse("2026-12-07T22:30:00Z"))
        val diaryRows = FakeJournalRepository()
        val events = FakeJournalQueries()
        val diary = JournalService(diaryRows, events, FakeInsightsQueries(), energy.questionRepo, energy.clock, ZoneOffset.UTC)
    }

    /** One question in the oracle's book. */
    private class Book(val start: Instant, val end: Instant) {
        /** The moments that name it now, and whether it was answered without anybody taking that back. */
        val answers = mutableSetOf<UUID>()
        var stays = false
        var aside = false
        val closed get() = stays || aside || answers.isNotEmpty()
    }

    private class Detected(val id: String, val start: Instant, val end: Instant)

    /** Section 20.6 in the oracle's own words: counted minute by minute. */
    private fun halfInside(m: Detected, q: Book): Boolean {
        val minutes = Duration.between(m.start, m.end).toMinutes()
        val inside = (0 until minutes).count { k ->
            val from = m.start.plusSeconds(60 * k)
            from >= q.start && from.plusSeconds(60) <= q.end
        }
        return inside * 2 >= minutes
    }

    @Test
    fun `a diary moment is open exactly when it was not acted on and no closed question holds half of it`() {
        val seen = mutableMapOf<String, Int>()
        fun saw(what: String) = seen.merge(what, 1, Int::plus)

        repeat(RUNS) { seed ->
            val random = Random(seed)
            val world = World()
            val day = Instant.parse("2026-12-07T00:00:00Z")
            fun minute(m: Int): Instant = day.plusSeconds(60L * m)

            val detected = (0 until 5).map { i ->
                val start = 9 * 60 + i * 150 + random.nextInt(60)
                val length = 20 + random.nextInt(70)
                val stress = random.nextBoolean()
                val type = if (stress) "STRESS" else "RECOVERY"
                world.events.events += StoredBbEvent(java.time.LocalDate.parse("2026-12-07"), type, minute(start), length * 60L, if (stress) -5 else 5)
                Detected("$type-${minute(start).epochSecond}", minute(start), minute(start + length))
            }
            val books = mutableMapOf<UUID, Book>()
            fun question() {
                val start = 9 * 60 + 5 * random.nextInt(140)
                val end = start + 15 + 5 * random.nextInt(40)
                val id = UUID(random.nextLong(), random.nextLong())
                world.energy.questionRepo.put(
                    u, StoredQuestion(id, java.time.LocalDate.parse("2026-12-07"), QuestionKind.STRESS, minute(start), minute(end), null, null, QuestionStatus.OPEN),
                )
                books[id] = Book(minute(start), minute(end))
            }
            repeat(2) { question() }

            /** Per device the answers it gave: moment id to question id. An undo names one of its own. */
            val devices = List(2) { mutableListOf<Pair<UUID, UUID>>() }
            val acted = mutableSetOf<String>()

            repeat(STEPS) {
                val diaryBefore = world.diaryRows.entries.toMap() to world.diaryRows.moments.toMap()
                val momentsBefore = world.energy.momentRepo.all(u).map { it.id }.toSet()
                val device = devices.random(random)
                val target = books.keys.randomOrNull(random)
                val action = ACTIONS.random(random)
                var removed: UUID? = null
                when (action) {
                    "answer" -> if (target != null) {
                        val moment = UUID(random.nextLong(), random.nextLong())
                        world.energy.moments.save(u, moment, world.energy.momentInput(at = "2026-12-07T12:00:00Z", question = target.toString()))
                        device += moment to target
                        books.getValue(target).let { it.answers += moment }
                    }
                    "nothing" -> if (target != null) {
                        world.energy.questions.nothing(u, target)
                        books.getValue(target).let { if (!it.closed) it.aside = true }
                    }
                    "undoNothing" -> if (target != null) {
                        world.energy.questions.undoNothing(u, target)
                        books.getValue(target).aside = false
                    }
                    "undo", "delete" -> device.randomOrNull(random)?.let { (moment, question) ->
                        val undo = action == "undo"
                        world.energy.moments.delete(u, moment, undo)
                        device.remove(moment to question)
                        removed = moment
                        books[question]?.let { book ->
                            val named = book.answers.remove(moment)
                            if (undo && named && book.answers.isEmpty()) book.stays = false // the last answer was taken back: what a plain delete left goes too
                            if (!undo && named) book.stays = true
                            if (undo && named && book.answers.isNotEmpty()) saw("another answer stands")
                        }
                    }
                    "label", "dismiss" -> {
                        val moment = detected.random(random)
                        val listed = world.diary.journal(u).moments.any { it.id == moment.id }
                        try {
                            if (action == "label") {
                                val kind = if (moment.id.startsWith("STRESS")) MomentKind.STRESSFUL else MomentKind.RELAXED
                                world.diary.label(u, moment.id, MomentRules.LABEL_OPTIONS.getValue(kind).first(), emptyList())
                            } else {
                                world.diary.dismiss(u, moment.id, null)
                            }
                            assertThat(moment.id).describedAs("seed $seed: acted on twice").isNotIn(acted)
                            acted += moment.id
                            if (!listed) saw("acted on what only Energie closed")
                        } catch (_: NoMomentException) {
                            assertThat(moment.id).describedAs("seed $seed: a second device lost its label").isIn(acted)
                        }
                    }
                    "wipe" -> {
                        world.energy.settingsRepo.rows.remove(u)
                        world.energy.momentRepo.wipe(u)
                        world.energy.questionRepo.wipe(u)
                        world.energy.settings.acceptConsent(u, EnergyConsent.CURRENT_VERSION)
                        books.clear()
                        devices.forEach { it.clear() }
                        repeat(2) { question() }
                    }
                }
                saw(action)

                val expected = detected.filter { m -> m.id !in acted && books.values.none { it.closed && halfInside(m, it) } }.map { it.id }
                val listed = world.diary.journal(u).moments.map { it.id }
                assertThat(listed).describedAs("seed $seed, after $action").containsExactlyInAnyOrderElementsOf(expected)
                if (listed.size < detected.size - acted.size) saw("closed by Energie")

                for ((id, book) in books) {
                    val stored = world.energy.questionRepo.find(u, id)?.question?.status
                    assertThat(stored != QuestionStatus.OPEN).describedAs("seed $seed, after $action: closed").isEqualTo(book.closed)
                }
                if (action !in setOf("label", "dismiss")) {
                    assertThat(world.diaryRows.entries.toMap() to world.diaryRows.moments.toMap()).describedAs("seed $seed: $action writes nothing to the diary").isEqualTo(diaryBefore)
                }
                val gone = momentsBefore - world.energy.momentRepo.all(u).map { it.id }.toSet()
                if (action != "wipe") assertThat(gone).describedAs("seed $seed: $action removes only what it names").isEqualTo(setOfNotNull(removed))
            }
        }
        for (what in ACTIONS + "another answer stands" + "acted on what only Energie closed" + "closed by Energie") {
            assertThat(seen[what] ?: 0).describedAs(what).isGreaterThan(20)
        }
    }

    @Test
    fun `a fall of three and a half hours that was answered leaves a stress moment at its end open`() {
        val world = World()
        fun at(time: String): Instant = Instant.parse("2026-12-07T$time:00Z")
        val date = java.time.LocalDate.parse("2026-12-07")
        val fall = StoredQuestion(UUID.randomUUID(), date, QuestionKind.DOWN, at("13:00"), at("16:30"), 70, 40, QuestionStatus.OPEN)
        world.energy.questionRepo.put(u, fall)
        world.events.events += StoredBbEvent(date, "STRESS", at("16:20"), 45 * 60, -5) // 16:20 to 17:05
        world.events.events += StoredBbEvent(date, "STRESS", at("14:00"), 45 * 60, -5)
        assertThat(world.diary.journal(u).moments).hasSize(2)

        world.energy.moments.save(u, UUID.randomUUID(), world.energy.momentInput(at = "2026-12-07T13:00:00Z", question = fall.id.toString()))

        assertThat(world.diary.journal(u).moments.map { it.id }).containsExactly("STRESS-${at("16:20").epochSecond}")
    }

    private companion object {
        const val RUNS = 150
        const val STEPS = 30
        val ACTIONS = listOf("answer", "answer", "nothing", "undoNothing", "undo", "delete", "label", "dismiss", "wipe").distinct()
    }
}
