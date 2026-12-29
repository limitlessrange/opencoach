package dev.opencoach.core.notify

import dev.opencoach.core.model.BodyPart
import dev.opencoach.core.builder.BodyPartWords
import dev.opencoach.core.plan.PlannedKind
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/**
 * ADR 0031 section 9 (rulings L6): the templates are the ADR table word for word (parsed from the ADR, both ways; the test
 * fails when the table is missing), the rendering rules under the table, and the lock-screen never-list (section 5, PO
 * doc section 2) over every rendering in both languages, details on and off.
 */
class PushWordsTest {

    private fun file(vararg candidates: String): Path {
        val found = candidates.map(Path::of).firstOrNull(Files::exists)
        assertThat(found).describedAs("one of ${candidates.toList()} exists").isNotNull()
        return checkNotNull(found)
    }

    private val adr = file("../../docs/adr/0031-push-notifications.md", "docs/adr/0031-push-notifications.md")
    private val design = file("../../docs/design/v4/notifications.md", "docs/design/v4/notifications.md")

    private fun row(line: String): Pair<String, PushWords.Entry> {
        val cells = line.trim().removePrefix("|").removeSuffix("|").split(" | ").map { it.trim() }
        assertThat(cells).describedAs(line).hasSize(3)
        return cells[0] to PushWords.Entry(cells[1], cells[2])
    }

    /** The `| push.* |` rows of ADR 0031 "### 9. Push words", up to the next section. */
    private fun adrTable(): Map<String, PushWords.Entry> {
        val lines = Files.readAllLines(adr)
        val from = lines.indexOfFirst { it.startsWith("### 9. Push words") }
        assertThat(from).describedAs("ADR 0031 has the section \"### 9. Push words\"").isGreaterThanOrEqualTo(0)
        val to = (from + 1 until lines.size).firstOrNull { lines[it].startsWith("### ") || lines[it].startsWith("## ") } ?: lines.size
        return lines.subList(from, to).filter { it.startsWith("| push.") }.associate(::row)
    }

    private val energyAdr = file("../../docs/adr/0034-energy-balance.md", "docs/adr/0034-energy-balance.md")
    private val batteriesAdr = file("../../docs/adr/0035-three-batteries.md", "docs/adr/0035-three-batteries.md")

    /** The `| push.* |` rows of ADR 0034 "#### 12.5 Push T6", which ADR 0031 section 9 gains (ADR 0034 section 14). */
    private fun energyTable(): Map<String, PushWords.Entry> {
        val lines = Files.readAllLines(energyAdr)
        val from = lines.indexOfFirst { it.startsWith("#### 12.5 Push T6") }
        assertThat(from).describedAs("ADR 0034 has the section \"#### 12.5 Push T6\"").isGreaterThanOrEqualTo(0)
        val to = (from + 1 until lines.size).firstOrNull { lines[it].startsWith("#") } ?: lines.size
        return lines.subList(from, to).filter { it.startsWith("| push.") }.associate(::row)
    }

    /** The `| push.* |` rows of ADR 0035 "#### 7.10 Amendment (2026-12-27, issue #245)", which ADR 0031 section 14 points to for T7. */
    private fun dayCheckTable(): Map<String, PushWords.Entry> {
        val lines = Files.readAllLines(batteriesAdr)
        val from = lines.indexOfFirst { it.startsWith("#### 7.10 Amendment") }
        assertThat(from).describedAs("ADR 0035 has the section \"#### 7.10 Amendment\"").isGreaterThanOrEqualTo(0)
        val to = (from + 1 until lines.size).firstOrNull { lines[it].startsWith("#") } ?: lines.size
        return lines.subList(from, to).filter { it.startsWith("| push.") }.associate(::row)
    }

    @Test
    fun `the templates equal the push words table of ADR 0031 section 9, ADR 0034 section 12 point 5 and ADR 0035 section 7_10, key for key and word for word, both ways`() {
        val energy = energyTable()
        assertThat(energy.keys).describedAs("the T6 rows were found and parsed")
            .containsExactlyInAnyOrder("push.energyLow.title", "push.energyLow.body", "push.energyLow.bodyDetails")
        val dayCheck = dayCheckTable()
        assertThat(dayCheck.keys).describedAs("the T7 rows were found and parsed").containsExactlyInAnyOrder("push.dayCheck.title", "push.dayCheck.body")
        val table = adrTable() + energy + dayCheck

        assertThat(table).describedAs("the section 9 table was found and parsed").hasSizeGreaterThanOrEqualTo(32)
        assertThat(PushWords.TABLE.keys).describedAs("no template that is not in the ADR, none missing").containsExactlyInAnyOrderElementsOf(table.keys)
        for ((key, entry) in table) assertThat(PushWords.TABLE.getValue(key)).describedAs(key).isEqualTo(entry)
    }

    @Test
    fun `the action words equal the feel block's feel GOOD and feel HARD words of design D79`() {
        val rows = Files.readAllLines(design).filter { it.startsWith("| feel.GOOD |") || it.startsWith("| feel.HARD |") }.associate(::row)

        assertThat(rows).describedAs("design D79 section 6.2 has feel.GOOD and feel.HARD").containsOnlyKeys("feel.GOOD", "feel.HARD")
        assertThat(PushWords.TABLE.getValue("push.workout.actionGood")).isEqualTo(rows.getValue("feel.GOOD"))
        assertThat(PushWords.TABLE.getValue("push.workout.actionHard")).isEqualTo(rows.getValue("feel.HARD"))
    }

    @Test
    fun `NL and EN have the same placeholders in every template`() {
        val placeholder = Regex("\\{[a-zA-Z]+}")
        for ((key, entry) in PushWords.TABLE) {
            assertThat(placeholder.findAll(entry.en).map { it.value }.toSet()).describedAs(key)
                .isEqualTo(placeholder.findAll(entry.nl).map { it.value }.toSet())
        }
    }

    // ------------------------------------------------------------------------------------------------ the rendering rules

    private val today = LocalDate.parse("2026-12-02")
    private fun run(id: Long = 42, meters: Double? = 5234.0, seconds: Double = 1830.0, typeKey: String? = "running", date: LocalDate = today) =
        NotifyActivity(id, typeKey, Instant.parse("2026-12-02T08:00:00Z"), date, seconds, meters)

    private fun workout(vararg activities: NotifyActivity, yesterday: Boolean = false, highlight: Highlight? = null) =
        PushContent.Workouts(activities.toList(), yesterday, highlight)

    @Test
    fun `details off gives title and body only, yesterday's title for an older one, the count for two or more`() {
        val single = PushWords.payload(workout(run()), "nl", details = false)
        assertThat(single).isEqualTo(
            PushPayload(
                "workout", "Training binnengekomen", "Hoe ging het?", "/workouts/42?feel=1", "workout",
                listOf(PushAction("GOOD", "Ging goed"), PushAction("HARD", "Zwaar")), 42,
            ),
        )
        assertThat(PushWords.payload(workout(run(), highlight = Highlight.LongestYear), "en", false).body).describedAs("no highlight with details off").isEqualTo("How did it go?")
        assertThat(PushWords.payload(workout(run(), yesterday = true), "nl", false).title).isEqualTo("Training van gisteren binnengekomen")
        assertThat(PushWords.payload(workout(run(), yesterday = true), "en", false).title).isEqualTo("Yesterday's workout synced")
        val many = PushWords.payload(workout(run(1), run(2), run(3)), "nl", false)
        assertThat(many).isEqualTo(PushPayload("workout", "3 trainingen binnengekomen", "Hoe ging het?", "/workouts", "workout"))
        assertThat(PushWords.payload(workout(run(1), run(2)), "en", true).title).describedAs("details do not change a merged push").isEqualTo("2 workouts synced")
    }

    @Test
    fun `details on today puts sport, km and duration in the title, the highlight in the body, or the plain body without one`() {
        assertThat(PushWords.payload(workout(run()), "nl", true).let { it.title to it.body }).isEqualTo("Hardlopen binnengekomen: 5,2 km, 31 min" to "Hoe ging het?")
        assertThat(PushWords.payload(workout(run(), highlight = Highlight.LongestYear), "nl", true).body).isEqualTo("Je langste dit jaar. Hoe ging het?")
        assertThat(PushWords.payload(workout(run(), highlight = Highlight.LongestMonth), "en", true).let { it.title to it.body })
            .isEqualTo("Run synced: 5.2 km, 31 min" to "Your longest this month. How did it go?")
        val strength = run(meters = null, seconds = 3900.0, typeKey = "strength_training")
        assertThat(PushWords.payload(workout(strength), "nl", true).title).isEqualTo("Kracht binnengekomen: 1 u 5 min")
        assertThat(PushWords.payload(workout(strength), "en", true).title).isEqualTo("Strength synced: 1 h 5 min")
        assertThat(PushWords.payload(workout(run(typeKey = "padel")), "en", true).title).describedAs("an unknown sport").isEqualTo("Workout synced: 5.2 km, 31 min")
    }

    @Test
    fun `details on yesterday gives the sport title and the numbers before the highlight, an empty highlight drops its space`() {
        val plain = PushWords.payload(workout(run(), yesterday = true), "nl", true)
        assertThat(plain.title to plain.body).isEqualTo("Hardlopen van gisteren binnengekomen" to "5,2 km, 31 min. Hoe ging het?")
        val counted = PushWords.payload(workout(run(), yesterday = true, highlight = Highlight.CountMonth(10)), "en", true)
        assertThat(counted.title to counted.body).isEqualTo("Yesterday's run synced" to "5.2 km, 31 min. Your 10th workout this month. How did it go?")
        val noKm = PushWords.payload(workout(run(meters = 0.0, seconds = 2700.0, typeKey = "yoga"), yesterday = true), "nl", true)
        assertThat(noKm.title to noKm.body).isEqualTo("Yoga van gisteren binnengekomen" to "45 min. Hoe ging het?")
    }

    @Test
    fun `the other types, the week with and without numbers, and the test push`() {
        assertThat(PushWords.payload(PushContent.WeighIn, "nl", true)).isEqualTo(
            PushPayload("weighIn", "Weegmoment", "Als het uitkomt: op je weegschaal of in Garmin Connect. Eén keer is genoeg.", "/gewicht", "weighIn"),
        )
        assertThat(PushWords.payload(PushContent.WeighInExtra, "en", false)).describedAs("A5: same type, title, route and tag, the extra body")
            .isEqualTo(PushPayload("weighIn", "Weigh-in", "One extra weigh-in helps this week.", "/gewicht", "weighIn"))
        assertThat(PushWords.payload(PushContent.BodyCheck, "en", true)).isEqualTo(PushPayload("bodyCheck", "Quick check-in", "One tap is enough.", "/body", "bodyCheck"))
        assertThat(PushWords.payload(PushContent.Garmin, "nl", false)).isEqualTo(
            PushPayload("garmin", "Garmin-koppeling", "Er komt geen nieuwe data binnen. Tik om te kijken.", "/settings", "garmin"),
        )
        val week = PushContent.Week(count = 4, seconds = 12_000.0, meters = 42_000.0, previousCount = 2)
        assertThat(PushWords.payload(week, "nl", false)).isEqualTo(PushPayload("week", "Je week", "Je weekoverzicht staat klaar.", "/verloop", "week"))
        assertThat(PushWords.payload(week, "nl", true).let { it.title to it.body }).isEqualTo("Je week: 4 trainingen" to "3 u 20 min in totaal, 42,0 km. Vorige week: 2.")
        assertThat(PushWords.payload(week.copy(meters = 0.0), "en", true).body).isEqualTo("3 h 20 min in total. Last week: 2.")
        assertThat(PushWords.test("en")).isEqualTo(PushPayload("test", "Test notification", "This is what an OpenCoach notification looks like.", "/settings", "test"))
    }

    @Test
    fun `durations are whole minutes, never a clock time`() {
        assertThat(PushWords.duration(2712.0, "nl")).isEqualTo("45 min")
        assertThat(PushWords.duration(3600.0, "en")).isEqualTo("1 h 0 min")
        assertThat(PushWords.duration(3900.0, "nl")).isEqualTo("1 u 5 min")
        assertThat(PushWords.km(5249.0, "nl")).isEqualTo("5,2")
        assertThat(PushWords.km(5250.0, "en")).isEqualTo("5.3")
    }

    // ------------------------------------------------------------------------------------------------ the never-list

    /** Every rendering the planner can produce: each type, each variant, each sport, both languages, details on and off. */
    private fun everyRendering(): List<Triple<String, Boolean, PushPayload>> {
        val sports = PlannedKind.entries.flatMap { it.typeKeys } + listOf("padel", null)
        val highlights = listOf(null, Highlight.LongestYear, Highlight.LongestMonth) + listOf(5, 10, 15, 20, 25, 30).map { Highlight.CountMonth(it) }
        val contents = buildList {
            for (sport in sports) for (meters in listOf(null, 0.0, 12_345.0)) for (highlight in highlights) for (yesterday in listOf(false, true)) {
                add(workout(run(meters = meters, seconds = 4_000.0, typeKey = sport), yesterday = yesterday, highlight = highlight))
            }
            for (n in 2..6) add(PushContent.Workouts((1..n).map { run(it.toLong()) }, false, null))
            add(PushContent.WeighIn)
            add(PushContent.WeighInExtra)
            add(PushContent.BodyCheck)
            add(PushContent.Garmin)
            add(PushContent.DayCheck)
            for (meters in listOf(0.0, 8_500.0)) add(PushContent.Week(3, 9_000.0, meters, 5))
            for (time in listOf(LocalTime.of(7, 0), LocalTime.of(14, 20), LocalTime.of(23, 55))) for (level in listOf(0, 7, 25, 60)) add(PushContent.EnergyLow(time, level))
        }
        return listOf("nl", "en").flatMap { language ->
            listOf(false, true).flatMap { details ->
                contents.map { Triple(language, details, PushWords.payload(it, language, details)) } + Triple(language, details, PushWords.test(language))
            }
        }
    }

    private val bodyWords: List<String> = buildList {
        for (base in BodyPartWords.BASE_IDS) {
            add(BodyPartWords.word(base, "nl"))
            add(BodyPartWords.word(base, "en"))
            add(base.replace('-', ' '))
        }
        BodyPart.entries.forEach { add(it.id); add(it.id.replace('-', ' ')) }
        BodyPart.entries.map { it.region }.distinct().forEach { add(it.replace('-', ' ')) }
    }.distinct()

    /**
     * ADR 0034 section 2.4 and D12: the medication words, the tiredness words of the check scale, "over je grens" and the fixed category labels
     * (not REST: "Rust even" is in the T6 body on purpose). The scale and category words are parsed from the ADR's section 12 tables.
     */
    private val energyNeverWords: List<String> = run {
        val pattern = Regex("^\\| energy\\.(check\\.[1-5]|cat\\.(VISIT|GROCERIES|THERAPY|NAP|SCREEN)) \\|")
        val rows = Files.readAllLines(energyAdr).filter { pattern.containsMatchIn(it) }.map(::row)
        assertThat(rows).describedAs("the check scale and category rows of ADR 0034 section 12 were parsed").hasSize(10)
        // ADR 0035 section 4.3: the three part names and the five answer words of section 7.1, NL and EN (16 words).
        val batteryPattern = Regex("^\\| battery\\.(name\\.(BODY|FEELING|MIND)|answer\\.[0-4]) \\|")
        val batteryRows = Files.readAllLines(batteriesAdr).filter { batteryPattern.containsMatchIn(it) }.map(::row)
        assertThat(batteryRows).describedAs("the part and answer rows of ADR 0035 section 7.1 were parsed").hasSize(8)
        (rows + batteryRows).flatMap { listOf(it.second.nl, it.second.en) }.map { it.lowercase() } +
            listOf("bètablokker", "beta blocker", "medicatie", "medication", "medicijn", "medicine", "over je grens", "over your limit")
    }

    /** PO doc section 2 and ADR 0031 section 5: weight, kcal, food, macros, sleep, HRV, readiness, verdict words, journal, key and sync errors. */
    private val neverWords = listOf(
        "gewicht", "weight", "kg", "kilo", "kcal", "calorie", "calories", "calorieën", "eten", "food", "voeding", "maaltijd", "meal",
        "macro", "macros", "eiwit", "protein", "koolhydraten", "carbs", "vet", "fat", "slaap", "sleep", "hrv", "readiness",
        "paraatheid", "herstel", "recovery", "stress", "body battery", "rustdag", "rest day", "train hard", "hard", "pittig",
        "voorzichtig", "careful", "fitter", "verdict", "dagboek", "journal", "sleutel", "key", "token", "fout", "error", "mislukt",
        "failed", "beter", "slechter", "better", "worse", "meer dan", "minder dan", "more than", "less than", "streak", "reeks",
    ) + energyNeverWords

    private fun words(payload: PushPayload) = listOf(payload.title, payload.body) + payload.actions.map { it.title }

    @Test
    fun `no rendering holds a never-list word, a body part or an exclamation mark, in any field of the payload`() {
        val renderings = everyRendering()
        assertThat(renderings).describedAs("renderings checked").hasSizeGreaterThan(1000)
        assertThat(bodyWords).describedAs("body words checked").hasSizeGreaterThan(100)
        fun has(text: String, word: String) = Regex("(?<![\\p{L}])" + Regex.escape(word.lowercase()) + "(?![\\p{L}])").containsMatchIn(text)
        for ((language, details, payload) in renderings) {
            // What a lock screen shows: no never-list word. The whole payload (the tap route too): no body part.
            val shown = words(payload).joinToString(" | ").lowercase()
            val whole = (words(payload) + listOf(payload.url, payload.type, payload.tag)).joinToString(" | ").lowercase()
            for (word in neverWords) assertThat(has(shown, word)).describedAs("'$word' in $language details=$details: $shown").isFalse()
            for (word in bodyWords) assertThat(has(whole, word)).describedAs("'$word' in $language details=$details: $whole").isFalse()
            assertThat(whole).describedAs("$language details=$details").doesNotContain("!")
        }
    }

    @Test
    fun `details off a payload has no digit but the merged count, details on only km, durations and counts`() {
        val countOnly = Regex("^\\d+ (trainingen binnengekomen|workouts synced)$")
        val allowedWithDetails = listOf(
            Regex("\\d+[.,]\\d km"), Regex("\\d+ [uh] \\d+ min"), Regex("\\d+ min"), Regex("^\\d+ (trainingen binnengekomen|workouts synced)$"),
            Regex("Je week: \\d+ trainingen"), Regex("Your week: \\d+ workouts"), Regex("(Vorige|Last) week: \\d+\\."),
            Regex("Je \\d+e training deze maand\\."), Regex("Your \\d+th workout this month\\."),
        )
        // ADR 0034 section 7.5: T6 always names the time ("Rond 14:20"); its level (a number after "op"/"at") only with details on.
        val clockPrefix = Regex("^(Rond|Around) \\d{2}:\\d{2} ")
        val energyLevel = Regex("(energie op|energy was at) \\d+")
        var withDigits = 0
        for ((language, details, payload) in everyRendering()) {
            // Only T6's body may carry a clock time, and only as its "Rond 14:20 " prefix; any other type or place with HH:mm fails below.
            val shown = if (payload.type == PushType.ENERGY_LOW.wire) listOf(payload.title, clockPrefix.replace(payload.body, "")) else words(payload)
            for (field in shown) {
                val rest = if (details) (allowedWithDetails + energyLevel).fold(field) { acc, it -> it.replace(acc, "") } else countOnly.replace(field, "")
                assertThat(rest).describedAs("$language details=$details: '$field'").doesNotContainPattern("\\d")
                if (field.any(Char::isDigit)) withDigits++
            }
        }
        assertThat(withDigits).describedAs("renderings with numbers were checked").isGreaterThan(100)
    }

    @Test
    fun `the body names the time and the level only with details on`() {
        val content = PushContent.EnergyLow(LocalTime.of(14, 20), 22)

        assertThat(PushWords.payload(content, "nl", false)).isEqualTo(
            PushPayload("energyLow", "Je energie is laag", "Rond 14:20 was je energie laag. Rust even, als dat kan.", "/energie", "energyLow"),
        )
        assertThat(PushWords.payload(content, "nl", true).body).isEqualTo("Rond 14:20 stond je energie op 22. Rust even, als dat kan.")
        assertThat(PushWords.payload(content, "en", false).let { it.title to it.body })
            .isEqualTo("Your energy is low" to "Around 14:20 your energy was low. Rest for a bit if you can.")
        assertThat(PushWords.payload(content, "en", true).body).isEqualTo("Around 14:20 your energy was at 22. Rest for a bit if you can.")
        for (language in listOf("nl", "en")) assertThat(PushWords.payload(content, language, false).body).describedAs("details off: no level").doesNotContain("22")
    }

    @Test
    fun `T6 has no actions and no activity, and neither its content nor its payload prints the level or time in a log line`() {
        for (language in listOf("nl", "en")) for (details in listOf(false, true)) {
            val payload = PushWords.payload(PushContent.EnergyLow(LocalTime.of(9, 5), 18), language, details)
            assertThat(payload.actions).isEmpty()
            assertThat(payload.activityId).isNull()
        }
        assertThat(PushContent.EnergyLow(LocalTime.of(9, 5), 18).toString()).doesNotContain("18").doesNotContain("9:05")
        val printed = PushWords.payload(PushContent.EnergyLow(LocalTime.of(9, 5), 18), "nl", true).toString()
        assertThat(printed).doesNotContain("18").doesNotContain("09:05").doesNotContain("energie")
    }

    @Test
    fun `T7 is one fixed text with the tap to today's check, with no detail version, no action and no part, answer or number`() {
        assertThat(PushWords.payload(PushContent.DayCheck, "nl", false)).isEqualTo(
            PushPayload("dayCheck", "Hoe was je dag?", "De vragen over je dag staan klaar.", "/energie?check=1", "dayCheck"),
        )
        assertThat(PushWords.payload(PushContent.DayCheck, "en", false)).isEqualTo(
            PushPayload("dayCheck", "How was your day?", "The questions about your day are ready.", "/energie?check=1", "dayCheck"),
        )
        for (language in listOf("nl", "en")) assertThat(PushWords.payload(PushContent.DayCheck, language, true)).describedAs("details change nothing")
            .isEqualTo(PushWords.payload(PushContent.DayCheck, language, false))
        assertThat(PushType.DAY_CHECK.wire).isEqualTo("dayCheck")
        assertThat(PushType.entries.last()).describedAs("T7 is last in the priority").isEqualTo(PushType.DAY_CHECK)
    }

    @Test
    fun `T3 never names the spot and has no actions, T2 T4 and T5 have no actions`() {
        for (language in listOf("nl", "en")) for (details in listOf(false, true)) {
            for (content in listOf(PushContent.BodyCheck, PushContent.WeighIn, PushContent.WeighInExtra, PushContent.Garmin, PushContent.Week(1, 60.0, 0.0, 0))) {
                val payload = PushWords.payload(content, language, details)
                assertThat(payload.actions).isEmpty()
                assertThat(payload.activityId).isNull()
            }
        }
    }
}
