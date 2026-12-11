package dev.garmincoach.core.coach

/** The CHECKIN and BODY_SPOT cards (ADR 0025 A10 and section 6), rendered like [ActionCards] from the stored payload. */
internal object CheckinCards {
    /** Energy first, then one line per answered spot, in the order the model sent them. */
    fun checkin(p: CheckinPayload, lang: String) = ActionCards.Rendered(
        CoachActionWords.text("action.CHECKIN.title", lang),
        listOfNotNull(p.energy?.takeIf { it in 1..ENERGY_LEVELS }?.let { CoachActionWords.text("action.CHECKIN.energy", lang, mapOf("value" to CheckinWords.energy(it, lang))) }) +
            p.spots.map {
                CoachActionWords.text("action.CHECKIN.spot", lang, mapOf("part" to CheckinWords.part(it.part, lang), "value" to CheckinWords.answer(it.answer, lang)))
            },
        CoachActionWords.text("action.CHECKIN.confirm", lang),
        CoachActionWords.text("action.CHECKIN.done", lang),
        listOf("checkin", "today"),
    )

    fun bodySpot(p: BodySpotPayload, lang: String) = ActionCards.Rendered(
        CoachActionWords.text("action.BODY_SPOT.title", lang, mapOf("part" to CheckinWords.part(p.part, lang))),
        // A10.6 b: a card line starts with a capital ("Pijn, matig").
        listOf(
            CoachActionWords.text("action.BODY_SPOT.line", lang, mapOf("kind" to CheckinWords.kind(p.spotKind, lang), "severity" to CheckinWords.severity(p.severity, lang)))
                .replaceFirstChar { it.uppercaseChar() },
        ),
        CoachActionWords.text("action.BODY_SPOT.confirm", lang),
        CoachActionWords.text("action.BODY_SPOT.done", lang),
        listOf("body", "today"),
    )

    private const val ENERGY_LEVELS = 5
}
