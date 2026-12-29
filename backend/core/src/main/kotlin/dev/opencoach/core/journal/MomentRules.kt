package dev.opencoach.core.journal

/** ADR 0010 section 5: the one place of the moment thresholds; tuned only through a ruling in the ADR. */
object MomentRules {
    const val RECOVERY_MIN_SECONDS = 1200L
    const val RECOVERY_MIN_IMPACT = 2
    const val NAP_MIN_SECONDS = 600L
    const val STRESS_MIN_SECONDS = 900L
    const val STRESS_MAX_IMPACT = -3

    /** HR context: minimum samples per window and minimum usual days, over this many previous local dates. */
    const val HR_MIN_SAMPLES = 3
    const val HR_MIN_USUAL_DAYS = 5
    const val HR_USUAL_DAYS = 14

    /** ADR 0034 section 20.6: how long an acted moment is taken to be when its Garmin event is not stored any more. */
    const val ACTED_MINUTES = 60L

    /** `momentLabelOptions` of `docs/adr/0010-journal-items.json`; a core test asserts equality. */
    val LABEL_OPTIONS: Map<MomentKind, List<JournalItem>> = mapOf(
        MomentKind.RELAXED to listOf(
            JournalItem.SPORTS_MASSAGE, JournalItem.SAUNA, JournalItem.STRETCHING,
            JournalItem.PHYSIO, JournalItem.FOAM_ROLLING, JournalItem.COLD_EXPOSURE,
        ),
        MomentKind.STRESSFUL to listOf(
            JournalItem.STRESSFUL_DAY, JournalItem.TRAVEL, JournalItem.ILL, JournalItem.LATE_CAFFEINE,
        ),
    )
}
