package dev.garmincoach.core.coach

import dev.garmincoach.core.body.BodyAnswer
import dev.garmincoach.core.body.BodyKind
import dev.garmincoach.core.body.BodyPart
import dev.garmincoach.core.body.BodySeverity
import dev.garmincoach.core.builder.BodyPartWords

/**
 * Server copies of the words the clients use for the check-in and the body log (ADR 0025 A10.4 and A10.5): the energy words of
 * the check-in controls, the follow-up answers, the kind and severity of a spot, and the body-map part with its side. A core test
 * compares them with the clients' word files (`frontend/lib/i18n`), so a changed word must change both.
 */
object CheckinWords {
    /** `energyWords` of the clients, for energy 1..5. */
    val ENERGY: List<CoachActionWords.Entry> = listOf(
        CoachActionWords.Entry("Leeg", "Empty"),
        CoachActionWords.Entry("Moe", "Tired"),
        CoachActionWords.Entry("Oké", "OK"),
        CoachActionWords.Entry("Fris", "Fresh"),
        CoachActionWords.Entry("Vol", "Full"),
    )

    /** `checkIn.answer` of the clients. */
    val ANSWER: Map<BodyAnswer, CoachActionWords.Entry> = mapOf(
        BodyAnswer.BETTER to CoachActionWords.Entry("Beter", "Better"),
        BodyAnswer.SAME to CoachActionWords.Entry("Hetzelfde", "Same"),
        BodyAnswer.WORSE to CoachActionWords.Entry("Slechter", "Worse"),
        BodyAnswer.GONE to CoachActionWords.Entry("Weg", "Gone"),
    )

    /** `kind` of the clients (lower case, as they use it in a sentence). */
    val KIND: Map<BodyKind, CoachActionWords.Entry> = mapOf(
        BodyKind.STIFF to CoachActionWords.Entry("stijf", "stiff"),
        BodyKind.SORE to CoachActionWords.Entry("spierpijn", "sore"),
        BodyKind.PAIN to CoachActionWords.Entry("pijn", "pain"),
    )

    /** `severity` of the clients. */
    val SEVERITY: Map<BodySeverity, CoachActionWords.Entry> = mapOf(
        BodySeverity.MILD to CoachActionWords.Entry("licht", "mild"),
        BodySeverity.MODERATE to CoachActionWords.Entry("matig", "moderate"),
        BodySeverity.BAD to CoachActionWords.Entry("ernstig", "bad"),
    )

    private fun pick(entry: CoachActionWords.Entry, language: String) = if (language == "en") entry.en else entry.nl

    fun energy(value: Int, language: String): String = pick(ENERGY[value - 1], language)

    fun answer(answer: BodyAnswer, language: String): String = pick(ANSWER.getValue(answer), language)

    fun kind(kind: BodyKind, language: String): String = pick(KIND.getValue(kind), language)

    fun severity(severity: BodySeverity, language: String): String = pick(SEVERITY.getValue(severity), language)

    /** The id of [part] without its side (`knee-left` -> `knee`). */
    fun base(part: BodyPart): String = if (part.side == null) part.id else part.id.removeSuffix("-left").removeSuffix("-right")

    /** The part as the clients' `parts.sideName` words it (`Linkerknie`, `Linker voorste schouder`, `Left knee`); the plain name when it has no side. */
    fun part(part: BodyPart, language: String): String {
        val lang = if (language == "en") "en" else "nl"
        val name = BodyPartWords.name(base(part), lang)
        val side = part.side ?: return name
        val left = side == dev.garmincoach.core.body.BodySide.LEFT
        if (lang == "en") return (if (left) "Left " else "Right ") + lowerFirst(name)
        val word = if (left) "Linker" else "Rechter"
        val joinable = name.all { it in 'A'..'Z' || it in 'a'..'z' || it in 'À'..'ÿ' } && name != name.uppercase()
        return if (joinable) word + name.lowercase() else "$word ${lowerFirst(name)}"
    }

    /** The client's `lowerFirst`: lowered unless the name starts with an acronym. */
    private fun lowerFirst(name: String): String =
        if (name.length >= 2 && name[0] in 'A'..'Z' && name[1] in 'a'..'z') name[0].lowercaseChar() + name.substring(1) else name
}
