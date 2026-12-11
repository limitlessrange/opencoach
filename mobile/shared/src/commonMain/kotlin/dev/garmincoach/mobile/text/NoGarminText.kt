package dev.garmincoach.mobile.text

import dev.garmincoach.mobile.api.ApiException
import dev.garmincoach.mobile.api.FunctionsView
import dev.garmincoach.mobile.api.GarminMode
import dev.garmincoach.mobile.api.ManualWorkout
import dev.garmincoach.mobile.api.PlanIntensity
import dev.garmincoach.mobile.api.PlannedKind
import dev.garmincoach.mobile.format.formatDayShort
import dev.garmincoach.mobile.format.formatNumber
import dev.garmincoach.mobile.format.formatWeekdayShort
import dev.garmincoach.mobile.i18n.Lang
import dev.garmincoach.mobile.i18n.noGarmin
import dev.garmincoach.mobile.i18n.onboarding
import dev.garmincoach.mobile.i18n.plan
import dev.garmincoach.mobile.state.LoadState

/**
 * Words and rules of the no-Garmin screens (ADR 0033 section 5 and section 13, design D92). The words are only
 * [dev.garmincoach.mobile.i18n.NoGarminDict]'s (plus the section 12 rows of [dev.garmincoach.mobile.i18n.OnboardingDict] E10, E29
 * and E30 reuse); this object decides which one a code or a state takes. Every 400 `field` of a manual write maps to its word
 * (ruling E10); a field this app does not know has no word of its own (the caller then says "Niet opgeslagen"), never a code on screen.
 */
object NoGarminText {
    /** The door to edit existing body data (E29): `fn.bodyData`, §12.2. */
    fun bodyDataDoor(lang: Lang): String = lang.onboarding["fn.bodyData"]

    /**
     * The words of a result key of [dev.garmincoach.mobile.state.ManualStore]: `fn.*` rows are §12's (the 409 line), `action.notSaved`
     * is the plan dictionary's, every other key a §13 row.
     */
    fun resultWord(key: String, lang: Lang): String = when {
        key.startsWith("fn.") -> lang.onboarding[key]
        key.startsWith("action.") -> lang.plan[key]
        else -> lang.noGarmin[key]
    }

    /** The mode on show: the answer of `GET /api/functions`; loading, an error or a code this app does not know read as CONNECTED (nothing hidden). */
    fun mode(state: LoadState<FunctionsView>): GarminMode {
        val garmin = (state as? LoadState.Data)?.value?.garmin ?: return GarminMode.CONNECTED
        return if (garmin == GarminMode.UNKNOWN) GarminMode.CONNECTED else garmin
    }

    /**
     * o3-fixes-2 C9: the mode once it is known, for the lines that name Garmin (the floor and learn lines, the chart key): null while
     * `GET /api/functions` loads (those lines then wait, so a NONE person never reads "Garmin" first). After any error (404, 5xx,
     * network: ADR 0033 section 9 "Compatibility", as the web), without a functions store at all ([state] null, an older host) and
     * for a code this app does not know, the mode is CONNECTED, as before O3.
     */
    fun knownMode(state: LoadState<FunctionsView>?): GarminMode? = when (state) {
        null -> GarminMode.CONNECTED
        is LoadState.Loading -> null
        is LoadState.Error -> GarminMode.CONNECTED
        is LoadState.Data -> state.value.garmin.let { if (it == GarminMode.UNKNOWN) GarminMode.CONNECTED else it }
    }

    /** True while the person has no Garmin data of their own: manual entry is open (section 5.3 and 5.5). */
    fun manualOpen(mode: GarminMode): Boolean = mode == GarminMode.NONE || mode == GarminMode.PENDING

    /** `409 GARMIN_CONNECTED` on any manual write (E10). */
    fun isConnected(e: ApiException): Boolean = e.status == 409 && e.code == "GARMIN_CONNECTED"

    /** The word key of a `400 WEIGHT_INVALID` field. */
    fun weightErrorKey(field: String?): String? = when (field) {
        "kg" -> "nog.weight.error.kg"
        "date" -> "nog.error.date"
        else -> null
    }

    /** The word key of a `400 WORKOUT_INVALID` field. */
    fun workoutErrorKey(field: String?): String? = when (field) {
        "date" -> "nog.error.date"
        "kind" -> "nog.workout.error.kind"
        "intensity" -> "nog.workout.error.intensity"
        "minutes" -> "nog.workout.error.minutes"
        "distanceKm" -> "nog.workout.error.distance"
        "title" -> "nog.workout.error.title"
        "planItem" -> "nog.workout.error.planItem"
        else -> null
    }

    /** The word key of a `400 BODY_INVALID` field, or of `BODY_UNDER_18` (which sits under Geboortejaar). */
    fun bodyErrorKey(code: String?, field: String?): String? {
        if (code == "BODY_UNDER_18") return "nog.body.error.BODY_UNDER_18"
        return when (field) {
            "heightCm" -> "nog.body.error.height"
            "birthYear" -> "nog.body.error.birthYear"
            "activity" -> "nog.body.error.activity"
            else -> null
        }
    }

    /** The field a body error belongs under (`BODY_UNDER_18` is Geboortejaar's). */
    fun bodyField(code: String?, field: String?): String? = if (code == "BODY_UNDER_18") "birthYear" else field

    /** "Opgeslagen." / "Verwijderd." and friends. */
    fun word(key: String, lang: Lang): String = lang.noGarmin[key]

    /**
     * Kind words for the entry track: the nine kinds in the contract order (o3-fixes-2 C8, the order of the REST enum and of the web):
     * Kracht, Hardlopen, Basketbal, Yoga, Fietsen, Wandelen, Rekken en losmaken, Zwemmen, Anders.
     */
    val kinds: List<PlannedKind> = listOf(
        PlannedKind.STRENGTH, PlannedKind.RUN, PlannedKind.BASKETBALL, PlannedKind.YOGA, PlannedKind.CYCLING,
        PlannedKind.WALK, PlannedKind.MOBILITY, PlannedKind.SWIM, PlannedKind.OTHER,
    )

    /** Rustig, Gewoon, Zwaar. */
    val intensities: List<PlanIntensity> = listOf(PlanIntensity.EASY, PlanIntensity.NORMAL, PlanIntensity.HARD)

    /** Only these kinds carry a distance (section 5.5). */
    fun hasDistance(kind: PlannedKind?): Boolean = kind != null && kind in SessionMinutes.LONG_KINDS

    /**
     * One row of the manual group: name, the meta parts ("za 5 dec", "0:35", "Gewoon"), the distance column, and the spoken label (D92).
     * [meta] joins the parts on one line as the Garmin rows do (a separator never starts a line); [stacked] puts each part, then the
     * distance, on its own line (o3-fixes-2 A2: at an accessibility size the distance is in the stack, like the Garmin rows).
     */
    data class WorkoutRow(val id: Long, val name: String, val parts: List<String>, val distance: String?, val spoken: String) {
        val meta: String get() = parts.joinToString("${Char(0xA0)}· ")
        val stacked: String get() = (parts + listOfNotNull(distance)).joinToString("\n")
    }

    fun workoutRow(w: ManualWorkout, lang: Lang): WorkoutRow {
        val name = PlanText.workoutTitle(w.title, w.kind, lang)
        val minutes = "${w.minutes / 60}:${(w.minutes % 60).toString().padStart(2, '0')}"
        val date = "${formatWeekdayShort(w.date, lang)}${Char(0xA0)}${formatDayShort(w.date, lang)}"
        val intensity = PlanText.intensity(w.intensity, lang)
        val distance = w.distanceKm?.let { "${formatNumber(it, lang, 1)}${Char(0xA0)}km" }
        val spoken = listOfNotNull(name, date.replace(Char(0xA0), ' '), minutes, intensity, distance?.replace(Char(0xA0), ' '), lang.noGarmin["nog.workout.manual"]).joinToString(", ")
        return WorkoutRow(w.id, name, listOf(date, minutes, intensity), distance, spoken)
    }
}
