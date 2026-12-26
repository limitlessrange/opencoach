package dev.opencoach.core.workout

/** How hard a done workout was, by Garmin's training effect. Not the intensity of a plan: that one is `plan.Intensity`. */
enum class Intensity { LIGHT, MODERATE, HARD, UNKNOWN }

/** ADR 0014 S11: the intensity of a done workout. */
object TrainingEffect {
    const val LIGHT_AEROBIC = 2.0
    const val LIGHT_ANAEROBIC = 1.0
    const val HARD_AEROBIC = 3.0
    const val HARD_ANAEROBIC = 2.0

    /** LIGHT aerobic < 2.0 and anaerobic < 1.0; HARD aerobic >= 3.0 or anaerobic >= 2.0; no aerobic TE: UNKNOWN. */
    fun intensity(aerobic: Double?, anaerobic: Double?): Intensity {
        if (aerobic == null) return Intensity.UNKNOWN
        val an = anaerobic ?: 0.0
        return when {
            aerobic >= HARD_AEROBIC || an >= HARD_ANAEROBIC -> Intensity.HARD
            aerobic < LIGHT_AEROBIC && an < LIGHT_ANAEROBIC -> Intensity.LIGHT
            else -> Intensity.MODERATE
        }
    }
}
