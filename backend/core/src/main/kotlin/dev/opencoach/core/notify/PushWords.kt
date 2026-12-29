package dev.opencoach.core.notify

import dev.opencoach.core.plan.PlannedKind
import dev.opencoach.core.plan.Words
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Every push word, NL and EN, in ONE place (ADR 0031 section 9, rulings L6). [TABLE] copies the ADR table verbatim (a
 * test parses the ADR and compares both ways); [payload] applies the section 9 rendering rules. No push calls the
 * language model; a payload never holds a never-list value (section 5): the contents carry none.
 */
object PushWords {
    data class Entry(val nl: String, val en: String)

    val TABLE: Map<String, Entry> = linkedMapOf(
        "push.workout.title" to Entry("Training binnengekomen", "Workout synced"),
        "push.workout.titleYesterday" to Entry("Training van gisteren binnengekomen", "Yesterday's workout synced"),
        "push.workout.titleMany" to Entry("{n} trainingen binnengekomen", "{n} workouts synced"),
        "push.workout.body" to Entry("Hoe ging het?", "How did it go?"),
        "push.workout.titleDetails" to Entry("{sport} binnengekomen: {km} km, {duration}", "{sport} synced: {km} km, {duration}"),
        "push.workout.titleDetailsNoKm" to Entry("{sport} binnengekomen: {duration}", "{sport} synced: {duration}"),
        "push.workout.titleYesterdaySport" to Entry("{sport} van gisteren binnengekomen", "Yesterday's {sport} synced"),
        "push.workout.bodyHighlight" to Entry("{highlight} Hoe ging het?", "{highlight} How did it go?"),
        "push.workout.bodyDetails" to Entry("{numbers}. {highlight} Hoe ging het?", "{numbers}. {highlight} How did it go?"),
        "push.workout.actionGood" to Entry("Ging goed", "Went well"),
        "push.workout.actionHard" to Entry("Zwaar", "Tough"),
        "push.highlight.longestYear" to Entry("Je langste dit jaar.", "Your longest this year."),
        "push.highlight.longestMonth" to Entry("Je langste deze maand.", "Your longest this month."),
        "push.highlight.countMonth" to Entry("Je {n}e training deze maand.", "Your {n}th workout this month."),
        "push.duration.min" to Entry("{m} min", "{m} min"),
        "push.duration.hm" to Entry("{h} u {m} min", "{h} h {m} min"),
        "push.weighIn.title" to Entry("Weegmoment", "Weigh-in"),
        "push.weighIn.body" to Entry(
            "Als het uitkomt: op je weegschaal of in Garmin Connect. Eén keer is genoeg.",
            "If it suits you: on your scale or in Garmin Connect. Once is enough.",
        ),
        "push.weighIn.bodyExtra" to Entry("Een extra keer wegen helpt deze week.", "One extra weigh-in helps this week."),
        "push.bodyCheck.title" to Entry("Even checken", "Quick check-in"),
        "push.bodyCheck.body" to Entry("Eén tik is genoeg.", "One tap is enough."),
        "push.garmin.title" to Entry("Garmin-koppeling", "Garmin connection"),
        "push.garmin.body" to Entry("Er komt geen nieuwe data binnen. Tik om te kijken.", "No new data is coming in. Tap to check."),
        "push.week.title" to Entry("Je week", "Your week"),
        "push.week.body" to Entry("Je weekoverzicht staat klaar.", "Your week is ready."),
        "push.week.titleDetails" to Entry("Je week: {n} trainingen", "Your week: {n} workouts"),
        "push.week.bodyDetails" to Entry("{duration} in totaal, {km} km. Vorige week: {nPrev}.", "{duration} in total, {km} km. Last week: {nPrev}."),
        "push.week.bodyDetailsNoKm" to Entry("{duration} in totaal. Vorige week: {nPrev}.", "{duration} in total. Last week: {nPrev}."),
        "push.energyLow.title" to Entry("Je energie is laag", "Your energy is low"),
        "push.energyLow.body" to Entry("Rond {time} was je energie laag. Rust even, als dat kan.", "Around {time} your energy was low. Rest for a bit if you can."),
        "push.energyLow.bodyDetails" to Entry(
            "Rond {time} stond je energie op {level}. Rust even, als dat kan.",
            "Around {time} your energy was at {level}. Rest for a bit if you can.",
        ),
        "push.dayCheck.title" to Entry("Hoe was je dag?", "How was your day?"),
        "push.dayCheck.body" to Entry("De vragen over je dag staan klaar.", "The questions about your day are ready."),
        "push.test.title" to Entry("Testmelding", "Test notification"),
        "push.test.body" to Entry("Zo ziet een melding van OpenCoach eruit.", "This is what an OpenCoach notification looks like."),
    )

    /** The feel values the T1 actions carry: the service worker PUTs `{feel: <action>}` (rulings L5). */
    val ACTION_GOOD: String = Feel.GOOD.name
    val ACTION_HARD: String = Feel.HARD.name

    /** The word of [key] in [language] (`en`, else Dutch), with `{name}` placeholders filled from [values]. */
    fun word(key: String, language: String, values: Map<String, String> = emptyMap()): String {
        val entry = checkNotNull(TABLE[key]) { "No push word $key" }
        var text = if (language == "en") entry.en else entry.nl
        for ((name, value) in values) text = text.replace("{$name}", value)
        check(!PLACEHOLDER.containsMatchIn(text)) { "Push word $key has an unfilled placeholder" }
        return text
    }

    /** `{km}`: kilometres with one decimal; a decimal comma in Dutch. */
    fun km(meters: Double, language: String): String {
        val text = BigDecimal.valueOf(meters / METERS_PER_KM).setScale(1, RoundingMode.HALF_UP).toPlainString()
        return if (language == "en") text else text.replace('.', ',')
    }

    /** `{duration}` (section 9): "45 min" under an hour, else "1 u 5 min" / "1 h 5 min"; whole minutes, never "45:12". */
    fun duration(seconds: Double, language: String): String {
        val minutes = (seconds / SECONDS_PER_MINUTE).roundToLong().coerceAtLeast(0)
        return if (minutes < MINUTES_PER_HOUR) {
            word("push.duration.min", language, mapOf("m" to minutes.toString()))
        } else {
            word("push.duration.hm", language, mapOf("h" to (minutes / MINUTES_PER_HOUR).toString(), "m" to (minutes % MINUTES_PER_HOUR).toString()))
        }
    }

    /** `{sport}` in lower case (the first letter of a rendered line is upper-cased); an unknown sport is "training"/"workout". */
    fun sport(typeKey: String?, language: String): String {
        val kind = PlannedKind.ofTypeKey(typeKey)?.takeIf { it != PlannedKind.OTHER }
        val word = kind?.let { Words.kind(it, language) } ?: if (language == "en") "Workout" else "Training"
        return word.lowercase(locale(language))
    }

    fun highlight(highlight: Highlight, language: String): String = when (highlight) {
        Highlight.LongestYear -> word("push.highlight.longestYear", language)
        Highlight.LongestMonth -> word("push.highlight.longestMonth", language)
        is Highlight.CountMonth -> word("push.highlight.countMonth", language, mapOf("n" to highlight.n.toString()))
    }

    /** The payload of [content] in [language], with training numbers only when [details] is on (section 5, section 9 rules). */
    fun payload(content: PushContent, language: String, details: Boolean): PushPayload = when (content) {
        is PushContent.Workouts -> workout(content, language, details)
        PushContent.WeighIn -> simple(PushType.WEIGH_IN, language, "/gewicht")
        PushContent.WeighInExtra -> PushType.WEIGH_IN.wire.let { type ->
            PushPayload(type, word("push.weighIn.title", language), word("push.weighIn.bodyExtra", language), "/gewicht", type)
        }
        PushContent.BodyCheck -> simple(PushType.BODY_CHECK, language, "/body")
        PushContent.Garmin -> simple(PushType.GARMIN, language, "/settings")
        is PushContent.Week -> week(content, language, details)
        is PushContent.EnergyLow -> energyLow(content, language, details)
        // ADR 0035 section 11.5: no detail version, nothing about a part, an answer or a number; the tap opens today's check
        PushContent.DayCheck -> PushType.DAY_CHECK.wire.let { type ->
            PushPayload(type, word("push.dayCheck.title", language), word("push.dayCheck.body", language), "/energie?check=1", type)
        }
    }

    /** ADR 0034 section 7.5: the time always ("Rond 14:20 ..."), the level only with [details] on; the tap opens Energie. */
    private fun energyLow(content: PushContent.EnergyLow, language: String, details: Boolean): PushPayload {
        val type = PushType.ENERGY_LOW.wire
        val time = content.time.format(CLOCK)
        val body = if (details) {
            word("push.energyLow.bodyDetails", language, mapOf("time" to time, "level" to content.level.toString()))
        } else {
            word("push.energyLow.body", language, mapOf("time" to time))
        }
        return PushPayload(type, word("push.energyLow.title", language), body, "/energie", type)
    }

    /** `POST /api/notifications/devices/{id}/test`: never in the ledger, tagged `test` so it replaces only another test. */
    fun test(language: String): PushPayload =
        PushPayload(type = TEST_TYPE, title = word("push.test.title", language), body = word("push.test.body", language), url = "/settings", tag = TEST_TYPE)

    const val TEST_TYPE = "test"

    private fun simple(type: PushType, language: String, url: String): PushPayload =
        PushPayload(type.wire, word("push.${type.wire}.title", language), word("push.${type.wire}.body", language), url, type.wire)

    private fun workout(content: PushContent.Workouts, language: String, details: Boolean): PushPayload {
        val type = PushType.WORKOUT.wire
        val single = content.activities.singleOrNull()
        if (single == null) {
            val title = word("push.workout.titleMany", language, mapOf("n" to content.activities.size.toString()))
            return PushPayload(type, title, word("push.workout.body", language), "/workouts", type)
        }
        val (title, body) = when {
            !details -> word(if (content.yesterday) "push.workout.titleYesterday" else "push.workout.title", language) to
                word("push.workout.body", language)
            content.yesterday -> {
                val numbers = numbers(single, language)
                val highlight = content.highlight?.let { highlight(it, language) } ?: ""
                word("push.workout.titleYesterdaySport", language, mapOf("sport" to sport(single.typeKey, language))) to
                    dropEmptyHighlight(word("push.workout.bodyDetails", language, mapOf("numbers" to numbers, "highlight" to highlight)))
            }
            else -> {
                val values = mapOf("sport" to sport(single.typeKey, language), "duration" to duration(single.durationSeconds ?: 0.0, language))
                val distance = single.distanceMeters?.takeIf { it > 0.0 }
                val title = if (distance != null) {
                    word("push.workout.titleDetails", language, values + ("km" to km(distance, language)))
                } else {
                    word("push.workout.titleDetailsNoKm", language, values)
                }
                val highlight = content.highlight
                title to if (highlight != null) word("push.workout.bodyHighlight", language, mapOf("highlight" to highlight(highlight, language)))
                else word("push.workout.body", language)
            }
        }
        return PushPayload(
            type = type,
            title = capitalised(title, language),
            body = body,
            url = "/workouts/${single.id}?feel=1",
            tag = type,
            actions = listOf(
                PushAction(ACTION_GOOD, word("push.workout.actionGood", language)),
                PushAction(ACTION_HARD, word("push.workout.actionHard", language)),
            ),
            activityId = single.id,
        )
    }

    /** `{numbers}`: "{km} km, {duration}", or "{duration}" without a distance. */
    private fun numbers(activity: NotifyActivity, language: String): String {
        val duration = duration(activity.durationSeconds ?: 0.0, language)
        val distance = activity.distanceMeters?.takeIf { it > 0.0 } ?: return duration
        return "${km(distance, language)} km, $duration"
    }

    /** Section 9: "An empty `{highlight}` drops its space." */
    private fun dropEmptyHighlight(text: String): String = text.replace(".  ", ". ")

    private fun week(content: PushContent.Week, language: String, details: Boolean): PushPayload {
        val type = PushType.WEEK.wire
        if (!details) return simple(PushType.WEEK, language, "/verloop")
        val title = word("push.week.titleDetails", language, mapOf("n" to content.count.toString()))
        val values = mapOf("duration" to duration(content.seconds, language), "nPrev" to content.previousCount.toString())
        val body = if (content.meters > 0.0) {
            word("push.week.bodyDetails", language, values + ("km" to km(content.meters, language)))
        } else {
            word("push.week.bodyDetailsNoKm", language, values)
        }
        return PushPayload(type, title, body, "/verloop", type)
    }

    private fun capitalised(text: String, language: String): String =
        text.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale(language)) else it.toString() }

    private fun locale(language: String): Locale = Locale.forLanguageTag(if (language == "en") "en" else "nl")

    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val PLACEHOLDER = Regex("\\{[a-zA-Z]+}")
    private const val METERS_PER_KM = 1000.0
    private const val SECONDS_PER_MINUTE = 60.0
    private const val MINUTES_PER_HOUR = 60L
}
