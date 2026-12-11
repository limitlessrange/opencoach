package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.BodySuggestions
import dev.garmincoach.mobile.api.ExerciseDetail
import dev.garmincoach.mobile.api.ExerciseRole
import dev.garmincoach.mobile.api.HeldAdvice
import dev.garmincoach.mobile.api.SuggestedExercise
import dev.garmincoach.mobile.api.SuggestionMode
import dev.garmincoach.mobile.api.SuggestionSpot
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.Lang.EN
import dev.garmincoach.mobile.i18n.body
import dev.garmincoach.mobile.i18n.strength

/** One exercise row of the spot page: English name, role word, small photo, and what the server says about today. */
data class SuggestionRow(
    val id: String,
    val name: String,
    val roleWord: String,
    val photo: String?,
    val doneToday: Boolean,
)

/** Every held strength weight of a spot as ONE row that opens Kracht: [head], then [items] ("A 30 kg · B 16 kg"). */
data class HeldLine(val head: String, val items: String)

/** The spot page's "Wat helpt" (ADR 0016 section 7), in the order of the rulings. */
data class SpotHelpModel(
    val heading: String,
    val aside: String,
    val modeLine: String,
    val physioLine: String?,
    /** STRETCH and MOBILITY rows (and the gentle ones). */
    val rows: List<SuggestionRow>,
    /** "Sterker maken": STRENGTH rows, only for a recurring spot. */
    val strongerHeading: String?,
    val strengthRows: List<SuggestionRow>,
    /** Null when nothing is held for this spot. */
    val held: HeldLine?,
)

/** One row of Kracht's "Voor je lichaam": the spot (line 1), "mode · N oefeningen" (line 2), › to the spot page. */
data class BodyRow(val part: String, val label: String, val modeWord: String, val detail: String, val spoken: String)

/** The exercise page. */
data class ExerciseModel(
    val title: String,
    val roleWord: String,
    val stepsHeading: String,
    val steps: List<String>,
    val musclesHeading: String,
    val muscles: String,
    val equipmentHeading: String,
    /** Null = no line (the library does not state it). */
    val equipment: String?,
    val garminHeading: String,
    /** The humanised Garmin exercise name; null when there is no exact match. */
    val garmin: String?,
    val photos: List<String>,
)

/** Words for the pain-aware coach. Structured API fields in; the backend sends codes and paths only. */
object BodyCoachText {
    /** A spot's help; null when the mode is unknown (a code the app has no words for is never shown raw). */
    fun spot(spot: SuggestionSpot, held: List<HeldAdvice>, lang: Lang): SpotHelpModel? {
        val t = lang.body
        val modeLine = t.modeLine[spot.mode] ?: return null
        val rest = spot.mode == SuggestionMode.REST
        val rows = if (rest) emptyList() else spot.exercises.filter { it.role != ExerciseRole.STRENGTH }.map { row(it, lang) }
        val strength = if (rest || !spot.recurring) emptyList() else spot.exercises.filter { it.role == ExerciseRole.STRENGTH }.map { row(it, lang) }
        return SpotHelpModel(
            heading = t.heading,
            aside = t.headingAside,
            modeLine = modeLine,
            physioLine = if (spot.physio) t.physioLine else null,
            rows = rows,
            strongerHeading = if (strength.isEmpty()) null else t.strongerHeading,
            strengthRows = strength,
            // P6: the held row shows in every mode, REST included.
            held = heldLine(held.filter { it.part == spot.part && it.stayKg != null }, lang),
        )
    }

    fun row(e: SuggestedExercise, lang: Lang): SuggestionRow =
        SuggestionRow(e.id, e.name, lang.body.roleWord[e.role].orEmpty(), e.photo, e.doneToday)

    fun rowSpoken(r: SuggestionRow, done: Boolean, lang: Lang): String = lang.body.rowSpoken(r.name, r.roleWord, done)

    fun heldLine(held: List<HeldAdvice>, lang: Lang): HeldLine? {
        if (held.isEmpty()) return null
        val t = lang.body
        val items = held.joinToString(" · ") { t.heldItem(StrengthText.label(it.exerciseKey, lang), lang.strength.kg(StrengthText.kg(it.stayKg, lang))) }
        return HeldLine(t.heldHead, items)
    }

    /** Kracht's "Voor je lichaam": one row per open spot, in the served order. */
    fun bodyRows(s: BodySuggestions, lang: Lang): List<BodyRow> {
        val t = lang.body
        return s.spots.mapNotNull { spot ->
            val word = t.modeWord[spot.mode] ?: return@mapNotNull null
            val label = BodyParts.label(spot.part, lang)
            val detail = if (spot.exercises.isEmpty()) word else "$word · ${t.exerciseCount(spot.exercises.size)}"
            BodyRow(spot.part, label, word, detail, t.bodyRowSpoken(label, detail))
        }
    }

    fun exercise(d: ExerciseDetail, lang: Lang): ExerciseModel {
        val t = lang.body
        val steps = (if (lang == EN) d.instructions.en else d.instructions.nl).ifEmpty { d.instructions.en }
        fun words(list: List<String>) = list.joinToString(", ") { t.muscles[it] ?: it }
        return ExerciseModel(
            title = d.name,
            roleWord = t.roleWord[d.role].orEmpty(),
            stepsHeading = t.stepsHeading,
            steps = steps,
            musclesHeading = t.musclesHeading,
            muscles = t.muscleLine(words(d.primaryMuscles), words(d.secondaryMuscles)),
            equipmentHeading = t.equipmentHeading,
            equipment = d.equipment?.let { t.equipment[it] ?: StrengthText.humanise(it) },
            garminHeading = t.garminHeading,
            garmin = d.garmin?.let { StrengthText.label(it, lang) },
            photos = d.photos,
        )
    }
}
