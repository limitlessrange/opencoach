package dev.opencoach.core.coach

import dev.opencoach.core.builder.StepDiff
import dev.opencoach.core.builder.WorkoutKind
import dev.opencoach.core.builder.WorkoutStep
import dev.opencoach.core.plan.Intensity
import dev.opencoach.core.plan.PlannedKind
import java.time.DayOfWeek
import java.time.LocalTime
import dev.opencoach.core.food.EstimatedItem
import dev.opencoach.core.food.FoodSlot
import dev.opencoach.core.food.FoodUnit
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate

/** ADR 0025 section 6: the server's words are the ADR's table, word for word, and the cards are built from them. */
class CoachActionWordsTest {
    private val adr: Path = listOf("../../docs/adr/0025-coach-as-hub.md", "docs/adr/0025-coach-as-hub.md").map(Path::of).first(Files::exists)

    private val adr26: Path = listOf("../../docs/adr/0026-coach-consults-and-workout-builder.md", "docs/adr/0026-coach-consults-and-workout-builder.md").map(Path::of).first(Files::exists)

    /** `| key | NL | EN |` rows of the lines [from] (inclusive) to [to] (exclusive) of [lines]. */
    private fun rows(lines: List<String>, from: Int, to: Int): Map<String, CoachActionWords.Entry> = lines.subList(from, to)
        .filter { it.startsWith("| ") && !it.startsWith("| Key") && !it.startsWith("|---") }
        .associate { line ->
            val cells = line.trim().removePrefix("|").removeSuffix("|").split(" | ").map { it.trim() }
            assertThat(cells).describedAs(line).hasSize(3)
            cells[0] to CoachActionWords.Entry(cells[1], cells[2])
        }

    /** The section 6 table of ADR 0025. */
    private fun adrTable(): Map<String, CoachActionWords.Entry> {
        val lines = Files.readAllLines(adr)
        return rows(lines, lines.indexOfFirst { it.startsWith("### 6.") }, lines.indexOfFirst { it.startsWith("### 7.") })
    }

    /** The SERVER card words of ADR 0026 section 6 (the table before "Client words"; the clients' own words are not the server's). */
    private fun adr26ServerTable(): Map<String, CoachActionWords.Entry> {
        val lines = Files.readAllLines(adr26)
        return rows(lines, lines.indexOfFirst { it.startsWith("### 6.") }, lines.indexOfFirst { it.startsWith("Client words") })
    }

    /** The A11 table of ADR 0025 (card words and the 13 `journal.item.*` rows): from the first table header after the A11 ruling to the note that follows it. */
    private fun adrA11Table(): Map<String, CoachActionWords.Entry> {
        val lines = Files.readAllLines(adr)
        val ruling = lines.indexOfFirst { it.startsWith("- **A11 ") }
        val from = (ruling until lines.size).first { lines[it].startsWith("| Key") }
        val to = (from until lines.size).first { lines[it].trimStart().startsWith("`journal.item.*` are copies") }
        return rows(lines, from, to)
    }

    /** The A24 table of ADR 0025 (the six FEEL words): from the first table header after the `- **A24 ` ruling to the first line after the table. */
    private fun adrA24Table(): Map<String, CoachActionWords.Entry> {
        val lines = Files.readAllLines(adr)
        val ruling = lines.indexOfFirst { it.startsWith("- **A24 ") }
        val from = (ruling until lines.size).first { lines[it].startsWith("| Key") }
        val to = (from until lines.size).first { !lines[it].startsWith("|") }
        return rows(lines, from, to)
    }

    @Test
    fun `the server words equal the A24 table of ADR 0025, six rows, and the two lines equal feel GOOD and HARD of the notification design`() {
        val table = adrA24Table()

        assertThat(table.keys).containsExactlyInAnyOrder(
            "action.FEEL.title", "action.FEEL.line.GOOD", "action.FEEL.line.HARD", "action.FEEL.workout", "action.FEEL.confirm", "action.FEEL.done",
        )
        assertThat(CoachActionWords.TABLE.filterKeys { it in table.keys }).isEqualTo(table)
        assertThat(CoachActionWords.TABLE.keys.filter { it.startsWith("action.FEEL.") }).describedAs("no FEEL word outside the table").containsExactlyInAnyOrderElementsOf(table.keys)
        val design = Files.readAllLines(listOf("../../docs/design/v4/notifications.md", "docs/design/v4/notifications.md").map(Path::of).first(Files::exists))
        fun designRow(key: String) = design.first { it.startsWith("| $key |") }.trim().removePrefix("|").removeSuffix("|").split(" | ").map { it.trim() }
        assertThat(designRow("feel.GOOD").drop(1)).containsExactly(table.getValue("action.FEEL.line.GOOD").nl, table.getValue("action.FEEL.line.GOOD").en)
        assertThat(designRow("feel.HARD").drop(1)).containsExactly(table.getValue("action.FEEL.line.HARD").nl, table.getValue("action.FEEL.line.HARD").en)
    }

    @Test
    fun `the server words equal the A11 table of ADR 0025, key for key and word for word, with all 13 journal items`() {
        val table = adrA11Table()

        assertThat(table.keys.filter { it.startsWith("journal.item.") }).describedAs("the journal item rows were parsed").hasSize(13)
        assertThat(table).describedAs("the A11 table was found and parsed").hasSize(36)
        assertThat(CoachActionWords.TABLE.filterKeys { it in table.keys }).isEqualTo(table)
        assertThat(CoachActionWords.TABLE.keys.filter { it.startsWith("journal.item.") || it.substringAfter("action.").substringBefore('.') in A11_KINDS })
            .describedAs("no A11 word in the server that is not in the table").containsExactlyInAnyOrderElementsOf(table.keys)
        for (item in dev.opencoach.core.journal.JournalItem.entries) {
            assertThat(table.keys).describedAs(item.name).contains("journal.item.${item.name}")
        }
    }

    private val A11_KINDS = setOf("JOURNAL", "WORKOUT_STATUS", "FOOD_EDIT", "FOOD_DELETE", "WEEK_DRAFT")

    @Test
    fun `the server words equal the tables of ADR 0025 section 6 and ADR 0026 section 6, key for key and word for word`() {
        val table = adrTable() + adr26ServerTable() + adrA11Table() + adrA24Table()

        assertThat(adrTable()).describedAs("the ADR 0025 table was found and parsed").hasSizeGreaterThan(20)
        assertThat(adr26ServerTable()).describedAs("the ADR 0026 server table was found and parsed").hasSize(24)
        assertThat(CoachActionWords.TABLE.keys).describedAs("keys").containsExactlyInAnyOrderElementsOf(table.keys)
        for ((key, entry) in table) {
            assertThat(CoachActionWords.TABLE.getValue(key)).describedAs(key).isEqualTo(entry)
        }
    }

    @Test
    fun `the cards of the workout builder use the dose format of ADR 0026 section 6`() {
        fun step(name: String, sets: Int = 3, reps: Int? = null, hold: Int? = null, duration: Int? = null, perSide: Boolean = false, kg: Double? = null) =
            WorkoutStep(null, name, null, sets, reps, hold, duration, perSide, kg, 30, "how", "why")
        val steps = listOf(
            step("Goblet squat", reps = 10, kg = 22.5),
            step("Wereldse rek", sets = 2, hold = 30, perSide = true),
            step("Wandelen", duration = 600),
            step("Plank", duration = 90),
            step("Armzwaai", reps = 12, perSide = true, kg = 20.0),
        )

        val nl = card(WorkoutNewPayload("Losmaken", WorkoutKind.MOBILITY, 25, steps, null, false))
        val en = card(WorkoutNewPayload("Loosen up", WorkoutKind.MOBILITY, 25, steps, null, false), language = "en")

        assertThat(nl.title).isEqualTo("Nieuwe workout · Losmaken, 25 min")
        assertThat(nl.lines).containsExactly(
            "Goblet squat · 3 × 10 · 22,5 kg", "Wereldse rek · 2 × 30 s per kant", "Wandelen · 3 × 10 min", "Plank · 3 × 90 s", "Armzwaai · 3 × 12 per kant · 20 kg",
        )
        assertThat(en.title).isEqualTo("New workout · Loosen up, 25 min")
        assertThat(en.lines[1]).isEqualTo("Wereldse rek · 2 × 30 s per side")
        assertThat(nl).matches { it.confirmLabel == "Bewaren" && it.kind == "WORKOUT_NEW" && it.refresh == listOf("workouts") }
    }

    @Test
    fun `a scheduled workout card ends with the schedule line from the words table, today or the weekday, NL and EN`() {
        val steps = listOf(WorkoutStep(null, "Wandoefening", null, 2, 8, null, null, false, null, 20, "how", "why"))
        val today = LocalDate.parse("2026-12-01")

        val todayNl = card(WorkoutNewPayload("Boven", WorkoutKind.STRENGTH, 50, steps, null, false, OneOffSchedule(today, java.time.LocalTime.of(16, 30))), today = today)
        val thursdayEn = card(
            WorkoutNewPayload("Upper", WorkoutKind.STRENGTH, 50, steps, null, false, OneOffSchedule(today.plusDays(2), java.time.LocalTime.of(7, 5))), language = "en", today = today,
        )

        assertThat(todayNl.lines.last()).isEqualTo("vandaag 16:30")
        assertThat(thursdayEn.lines.last()).isEqualTo("thursday 07:05")
        assertThat(todayNl.refresh).containsExactly("workouts", "week", "today")
        assertThat(CoachActionWords.TABLE.getValue("action.WORKOUT_NEW.lineSchedule")).isEqualTo(CoachActionWords.Entry("{day} {time}", "{day} {time}"))
    }

    @Test
    fun `a change card lists the added, removed and dose-changed steps`() {
        fun step(name: String, id: String? = null, reps: Int = 10) = WorkoutStep(id, name, null, 3, reps, null, null, false, null, 30, null, "why")
        val before = listOf(step("Squat", "Squat"), step("Plank", "Plank"), step("Cat stretch", "Cat_Stretch"))
        val after = listOf(step("Squat", "Squat", reps = 12), step("Cat stretch", "Cat_Stretch"), step("Hip circles", "Hip_Circles"))

        val c = card(WorkoutChangePayload(7, "Kracht", "Kracht thuis", 30, after, StepDiff.of(before, after)))

        assertThat(c.title).isEqualTo("Workout aanpassen · Kracht")
        assertThat(c.lines).containsExactly("Nieuwe naam: Kracht thuis", "Duur: 30 min", "+ Hip circles · 3 × 10", "− Plank", "Squat · 3 × 12")
        assertThat(card(WorkoutChangePayload(7, "Kracht", null, null, after, StepDiff.of(before, after)), language = "en").title).isEqualTo("Change workout · Kracht")
    }

    @Test
    fun `a change card renders a new rest and a new order with their words`() {
        fun step(id: String, rest: Int = 30) = WorkoutStep(id, id, null, 3, 10, null, null, false, null, rest, null, "why")
        val before = listOf(step("A"), step("B"))
        val after = listOf(step("B"), step("A", rest = 45))

        val nl = card(WorkoutChangePayload(7, "Kracht", null, null, after, StepDiff.of(before, after)))
        val en = card(WorkoutChangePayload(7, "Kracht", null, null, after, StepDiff.of(before, after)), language = "en")

        assertThat(nl.lines).containsExactly("A · 45 s rust", "Nieuwe volgorde")
        assertThat(en.lines).containsExactly("A · 45 s rest", "New order")
    }

    @Test
    fun `focus, schedule and close cards name what the tap does`() {
        val focus = card(FocusPayload("Stijve schouders", "Mobiliteit twee keer per week", LocalDate.parse("2026-12-14")))
        val schedule = card(WorkoutSchedulePayload(7, "Losmaken", listOf(DayOfWeek.WEDNESDAY, DayOfWeek.MONDAY), LocalTime.of(18, 0), Intensity.EASY, 25, PlannedKind.MOBILITY))
        val close = card(FocusClosePayload(3, "Stijve schouders", "Beweeglijker, de workout blijft"), ActionStatus.DONE)

        assertThat(focus.title).isEqualTo("Focus vastleggen · Stijve schouders")
        assertThat(focus.lines).containsExactly("Terugkijken op 14 december")
        assertThat(schedule.title).isEqualTo("Inplannen · Losmaken, ma, wo")
        assertThat(schedule.lines).containsExactly("ma 18:00 · Losmaken · 25 min", "wo 18:00 · Losmaken · 25 min")
        assertThat(close.title).isEqualTo("Focus afsluiten · Stijve schouders")
        assertThat(close.lines).containsExactly("Beweeglijker, de workout blijft")
        assertThat(close.doneText).isEqualTo("Afgesloten.")
    }

    @Test
    fun `every payload of the workout builder survives its stored JSON form`() {
        val step = WorkoutStep("Goblet_Squat", "Goblet Squat", "SQUAT.GOBLET_SQUAT", 3, 10, null, null, false, 22.5, 45, null, "Diep zakken")
        val own = WorkoutStep(null, "Wandoefening", null, 2, null, 20, null, true, null, 20, "Schuif langs de muur", "Ruimte voor je schouderbladen")
        val payloads = listOf(
            FocusPayload("Stijf", "Mobiliteit", LocalDate.parse("2026-12-14")),
            WorkoutNewPayload("Losmaken", WorkoutKind.MIXED, 25, listOf(step, own), 4L, false),
            WorkoutNewPayload("Losmaken", WorkoutKind.MOBILITY, 25, listOf(own), null, true),
            WorkoutChangePayload(7, "Kracht", null, 40, listOf(step), StepDiff(listOf(step), listOf("Plank"), listOf(own), listOf(step), true)),
            WorkoutSchedulePayload(7, "Losmaken", listOf(DayOfWeek.MONDAY), LocalTime.of(18, 0), Intensity.NORMAL, 25, PlannedKind.STRENGTH),
            FocusClosePayload(3, "Stijf", "Klaar"),
        )

        for (p in payloads) {
            assertThat(ActionPayloads.fromJson(p.kind, ActionPayloads.toJson(p))).describedAs(p.kind.name).isEqualTo(p)
        }
    }

    private val bread = EstimatedItem("Brood met kaas", 2.0, FoodUnit.SERVING, 320.0, 16.0, 38.5, 10.0)

    private fun card(payload: ActionPayload, status: ActionStatus = ActionStatus.OPEN, language: String = "nl", today: LocalDate = LocalDate.parse("2026-11-30")) =
        ActionCards.render(CoachAction(5, 1, status, payload, Instant.EPOCH, null, null), language, today)

    @Test
    fun `a food card in Dutch uses the decimal comma, the meal word in lower case and today or yesterday`() {
        val milk = EstimatedItem("Melk", 200.0, FoodUnit.MILLILITRE, 92.5, 6.5, null, null)
        val c = card(FoodLogPayload(LocalDate.parse("2026-11-29"), FoodSlot.BREAKFAST, listOf(bread, milk), dropped = 1))

        assertThat(c.title).isEqualTo("Eten loggen · ontbijt, gisteren")
        assertThat(c.lines).containsExactly(
            "Brood met kaas · 2 porties · 320 kcal",
            "Melk · 200 ml · 93 kcal",
            "Samen 413 kcal, 22,5 g eiwit",
            "1 onderdeel kon de coach niet goed schatten en staat er niet bij.",
        )
        assertThat(c).matches { it.confirmLabel == "Toevoegen" && it.dismissLabel == "Niet nu" && it.doneText == null && it.kind == "FOOD_LOG" }
    }

    @Test
    fun `a food card in English and a day further back shows the date`() {
        val c = card(FoodLogPayload(LocalDate.parse("2026-11-05"), FoodSlot.DINNER, listOf(bread), 0), language = "en")

        assertThat(c.title).isEqualTo("Log food · dinner, 5 November")
        assertThat(c.lines.first()).isEqualTo("Brood met kaas · 2 servings · 320 kcal")
        assertThat(c.confirmLabel).isEqualTo("Add")
    }

    @Test
    fun `a dismissed card about how a workout went says not saved, because the workout may well be done (issue 247)`() {
        val day = LocalDate.parse("2026-11-30")
        val feel = FeelPayload(7, dev.opencoach.core.notify.Feel.GOOD, day, "running")
        val status = WorkoutStatusPayload(7, "Rustige duurloop", day, dev.opencoach.core.plan.WorkoutStatus.DONE)

        for (payload in listOf(feel, status)) {
            assertThat(card(payload, ActionStatus.DISMISSED).doneText).isEqualTo("Niet opgeslagen.")
            assertThat(card(payload, ActionStatus.DISMISSED, language = "en").doneText).isEqualTo("Not saved.")
            assertThat(card(payload, ActionStatus.FAILED).doneText).isEqualTo("Dit lukte niet meer; er is niets veranderd.")
        }
    }

    @Test
    fun `the done text is the one of the status (DONE, DISMISSED or FAILED) and null while open`() {
        val payload = FoodLogPayload(LocalDate.parse("2026-11-30"), FoodSlot.LUNCH, listOf(bread), 0)

        assertThat(card(payload).doneText).isNull()
        assertThat(card(payload, ActionStatus.DONE).doneText).isEqualTo("Toegevoegd bij lunch.")
        assertThat(card(payload, ActionStatus.DISMISSED).doneText).isEqualTo("Niet gedaan.")
        assertThat(card(payload, ActionStatus.FAILED).doneText).isEqualTo("Dit lukte niet meer; er is niets veranderd.")
    }

    @Test
    fun `a profile card names each field with the label of the Settings form`() {
        val c = card(
            ProfilePayload(
                listOf(
                    ProfileChange("goalText", "Afvallen"), ProfileChange("weightGoalKg", "79,5"), ProfileChange("weightGoalDate", "2027-03-01"),
                    ProfileChange("earliest", "06:45"), ProfileChange("mealSlots", listOf("breakfast", "dinner")), ProfileChange("weightPaceKgPerWeek", "0,25"),
                ),
            ),
        )

        assertThat(c.title).isEqualTo("Je profiel bijwerken")
        assertThat(c.lines).containsExactly(
            "Wat je wilt bereiken: Afvallen", "Streefgewicht: 79,5 kg", "Wanneer: 1 maart 2027", "Vroegst om: 06:45", "Maaltijden in je plan: Ontbijt, Avondeten", "Hoe snel: 0,25 kg per week",
        )
        assertThat(c).matches { it.confirmLabel == "Opslaan" && it.refresh == listOf("profile") }
    }

    @Test
    fun `a weight direction card shows the combined result with the pace the direction ends on (ADR 0022 F23)`() {
        fun lines(value: String, language: String = "nl") = card(ProfilePayload(listOf(ProfileChange("weightDirection", value))), language = language).lines

        assertThat(lines("GAIN")).containsExactly("Afvallen of aankomen: Aankomen, 0,25 kg per week")
        assertThat(lines("LOSE")).containsExactly("Afvallen of aankomen: Afvallen, 0,5 kg per week")
        assertThat(lines("HOLD")).containsExactly("Afvallen of aankomen: Gewicht houden")
        assertThat(lines("GAIN", "en")).containsExactly("Lose or gain: Gain 0.25 kg a week")
        assertThat(lines("HOLD", "en")).containsExactly("Lose or gain: Maintain weight")
    }

    @Test
    fun `a pace card of 0 reads Gewicht houden, not the old Gewicht vasthouden`() {
        assertThat(card(ProfilePayload(listOf(ProfileChange("weightPaceKgPerWeek", "0")))).lines).containsExactly("Hoe snel: Gewicht houden")
        assertThat(card(ProfilePayload(listOf(ProfileChange("weightPaceKgPerWeek", "0"))), language = "en").lines).containsExactly("How fast: Maintain weight")
    }

    @Test
    fun `a carbGuide profile card uses the label of the Settings switch and says on or off (ADR 0022 F22)`() {
        assertThat(card(ProfilePayload(listOf(ProfileChange("carbGuide", "true")))).lines).containsExactly("Koolhydraten voor je training: aan")
        assertThat(card(ProfilePayload(listOf(ProfileChange("carbGuide", "false")))).lines).containsExactly("Koolhydraten voor je training: uit")
    }

    @Test
    fun `a weighDays profile card uses D80's label and the short day names, or Geen vaste dagen (ADR 0022 F25)`() {
        assertThat(card(ProfilePayload(listOf(ProfileChange("weighDays", "[\"FRIDAY\",\"MONDAY\",\"WEDNESDAY\"]")))).lines).containsExactly("Weegdagen: ma, wo, vr")
        assertThat(card(ProfilePayload(listOf(ProfileChange("weighDays", "[1,3]"))), language = "en").lines).containsExactly("Weigh days: Mon, Wed")
        assertThat(card(ProfilePayload(listOf(ProfileChange("weighDays", "[]")))).lines).containsExactly("Weegdagen: Geen vaste dagen")
    }

    @Test
    fun `a link has the label of its route and an unknown route has none`() {
        assertThat(ActionCards.link("workout:12", "nl")).isEqualTo(LinkView("workout:12", "Open deze training"))
        assertThat(ActionCards.link("settings:coach", "en")).isEqualTo(LinkView("settings:coach", "Coach settings"))
        assertThat(ActionCards.link("food:2026-11-30", "nl")?.label).isEqualTo("Open Eten")
        assertThat(ActionCards.link("nonsense", "nl")).isNull()
    }

    @Test
    fun `a food name that looks like a placeholder stays literal`() {
        val sneaky = EstimatedItem("Reep {kcal} {slot}", 1.0, FoodUnit.GRAM, 100.0, null, null, null)

        val c = card(FoodLogPayload(LocalDate.parse("2026-11-30"), FoodSlot.SNACK, listOf(sneaky), 0))

        assertThat(c.lines.single()).isEqualTo("Reep {kcal} {slot} · 1 g · 100 kcal")
    }

    @Test
    fun `numbers are grouped like the clients, NL 1_850 and EN 1,850`() {
        val big = EstimatedItem("Maaltijd", 1250.5, FoodUnit.GRAM, 1850.0, 1234.5, null, null)
        val payload = FoodLogPayload(LocalDate.parse("2026-11-30"), FoodSlot.DINNER, listOf(big), 0)

        assertThat(card(payload).lines).containsExactly("Maaltijd · 1.250,5 g · 1.850 kcal", "Samen 1.850 kcal, 1.234,5 g eiwit")
        assertThat(card(payload, language = "en").lines).containsExactly("Maaltijd · 1,250.5 g · 1,850 kcal", "Total 1,850 kcal, 1,234.5 g protein")
    }

    @Test
    fun `the dropped line has a one and an other form`() {
        val one = card(FoodLogPayload(LocalDate.parse("2026-11-30"), FoodSlot.DINNER, listOf(bread), 1)).lines.last()
        val three = card(FoodLogPayload(LocalDate.parse("2026-11-30"), FoodSlot.DINNER, listOf(bread), 3)).lines.last()
        val en = card(FoodLogPayload(LocalDate.parse("2026-11-30"), FoodSlot.DINNER, listOf(bread), 3), language = "en").lines.last()

        assertThat(one).isEqualTo("1 onderdeel kon de coach niet goed schatten en staat er niet bij.")
        assertThat(three).isEqualTo("3 onderdelen kon de coach niet goed schatten; ze staan er niet bij.")
        assertThat(en).isEqualTo("The coach couldn't estimate 3 items well; they are left out.")
    }

    private val snapshot = FoodSnapshot(LocalDate.parse("2026-11-30"), FoodSlot.LUNCH, "Brood met kaas", 2.0, FoodUnit.SERVING, 320.0, 16.0, 38.0, 10.0)

    @Test
    fun `a journal card names the day, the item in the person's words, the time and the body parts, in NL and EN`() {
        val p = JournalPayload(LocalDate.parse("2026-11-29"), dev.opencoach.core.journal.JournalItem.SPORTS_MASSAGE, LocalTime.of(14, 30), listOf(dev.opencoach.core.model.BodyPart.LOWER_BACK))
        val sauna = JournalPayload(LocalDate.parse("2026-11-30"), dev.opencoach.core.journal.JournalItem.SAUNA, null, emptyList())

        assertThat(card(p).title).isEqualTo("Dagboek · gisteren")
        assertThat(card(p).lines).containsExactly("Sportmassage · 14:30 · Onderrug")
        assertThat(card(p, language = "en").title).isEqualTo("Journal · yesterday")
        assertThat(card(sauna).lines).containsExactly("Sauna")
        assertThat(card(sauna, language = "en").lines).containsExactly("Sauna")
        assertThat(card(sauna)).matches { it.confirmLabel == "Vastleggen" && it.refresh == listOf("journal", "today") && it.kind == "JOURNAL" }
        assertThat(card(sauna, ActionStatus.DONE).doneText).isEqualTo("Staat in je dagboek.")
        assertThat(ActionCards.render(CoachAction(5, 1, ActionStatus.DONE, sauna, Instant.EPOCH, null, ActionCards.NOTHING_NEW), "nl", LocalDate.parse("2026-11-30")).doneText)
            .isEqualTo("Dit stond er al in; er is niets veranderd.")
    }

    @Test
    fun `a workout status card names the workout and its day and the new status`() {
        val p = WorkoutStatusPayload(7, "Rustige duurloop", LocalDate.parse("2026-11-28"), dev.opencoach.core.plan.WorkoutStatus.SKIPPED)

        assertThat(card(p).title).isEqualTo("Training bijwerken · Rustige duurloop, 28 november")
        assertThat(card(p).lines).containsExactly("Overgeslagen")
        assertThat(card(p, language = "en").title).isEqualTo("Update workout · Rustige duurloop, 28 November")
        assertThat(card(p, language = "en").lines).containsExactly("Skipped")
        assertThat(card(p)).matches { it.refresh == listOf("week", "today") && it.confirmLabel == "Bijwerken" }
    }

    @Test
    fun `a food edit card shows Was and Wordt from the entry at card time and the patch, and a slot move on both lines`() {
        val after = snapshot.copy(amount = 1.0, kcal = 160.0)
        val p = FoodEditPayload(9, snapshot, FoodPatch(1.0, null, 160.0, null, null, null, null), after)

        assertThat(card(p).title).isEqualTo("Eten aanpassen · Brood met kaas")
        assertThat(card(p).lines).containsExactly("Was: 2 porties · 320 kcal", "Wordt: 1 portie · 160 kcal")
        assertThat(card(p, language = "en").lines).containsExactly("Was: 2 servings · 320 kcal", "Becomes: 1 serving · 160 kcal")
        val moved = FoodEditPayload(9, snapshot, FoodPatch(null, null, null, null, null, null, FoodSlot.DINNER), snapshot.copy(slot = FoodSlot.DINNER))
        assertThat(card(moved).lines).containsExactly("Was: 2 porties · 320 kcal · Lunch", "Wordt: 2 porties · 320 kcal · Avondeten")
        assertThat(card(p)).matches { it.refresh == listOf("food") && it.confirmLabel == "Aanpassen" }
    }

    @Test
    fun `a food delete card names the slot, the day and the entry`() {
        val p = FoodDeletePayload(9, snapshot.copy(date = LocalDate.parse("2026-11-29")))

        assertThat(card(p).title).isEqualTo("Eten verwijderen · lunch, gisteren")
        assertThat(card(p).lines).containsExactly("Brood met kaas · 2 porties · 320 kcal")
        assertThat(card(p, language = "en").title).isEqualTo("Remove food · lunch, yesterday")
        assertThat(card(p)).matches { it.refresh == listOf("food") && it.confirmLabel == "Verwijderen" }
        assertThat(card(p, ActionStatus.DONE).doneText).isEqualTo("Verwijderd.")
    }

    @Test
    fun `a week draft card writes the week like the Week tab, with the month on both ends when they differ`() {
        assertThat(card(WeekDraftPayload(LocalDate.parse("2026-12-07"))).title).isEqualTo("Nieuw weekvoorstel · 7 – 13 december")
        assertThat(card(WeekDraftPayload(LocalDate.parse("2026-11-30"))).title).isEqualTo("Nieuw weekvoorstel · 30 november – 6 december")
        assertThat(card(WeekDraftPayload(LocalDate.parse("2026-11-30")), language = "en").title).isEqualTo("New week proposal · 30 November – 6 December")
        assertThat(card(WeekDraftPayload(LocalDate.parse("2026-11-30"))))
            .matches { it.refresh == listOf("week") && it.lines.single().startsWith("De coach maakt een nieuw voorstel.") && it.confirmLabel == "Voorstel maken" }
    }

    @Test
    fun `every payload of the A11 kinds survives its stored JSON form`() {
        val payloads = listOf(
            JournalPayload(LocalDate.parse("2026-11-30"), dev.opencoach.core.journal.JournalItem.PHYSIO, LocalTime.of(9, 5), listOf(dev.opencoach.core.model.BodyPart.KNEE_LEFT)),
            JournalPayload(LocalDate.parse("2026-11-29"), dev.opencoach.core.journal.JournalItem.ALCOHOL, null, emptyList()),
            WorkoutStatusPayload(7, "Duurloop", LocalDate.parse("2026-11-28"), dev.opencoach.core.plan.WorkoutStatus.DONE),
            FoodEditPayload(9, snapshot, FoodPatch(1.0, FoodUnit.GRAM, 160.5, 8.0, null, 5.0, FoodSlot.SNACK), snapshot.copy(amount = 1.0, kcal = 160.5, slot = FoodSlot.SNACK)),
            FoodEditPayload(9, snapshot.copy(proteinG = null), FoodPatch(null, null, null, null, null, null, FoodSlot.DINNER), snapshot.copy(slot = FoodSlot.DINNER)),
            FoodDeletePayload(9, snapshot),
            WeekDraftPayload(LocalDate.parse("2026-12-07")),
        )

        for (p in payloads) {
            assertThat(ActionPayloads.fromJson(p.kind, ActionPayloads.toJson(p))).describedAs(p.kind.name).isEqualTo(p)
        }
    }

    @Test
    fun `a date in another year than today shows the year`() {
        val c = card(FoodLogPayload(LocalDate.parse("2026-12-28"), FoodSlot.DINNER, listOf(bread), 0), today = LocalDate.parse("2027-01-10"))

        assertThat(c.title).isEqualTo("Eten loggen · avondeten, 28 december 2026")
    }
}
