package dev.garmincoach.core.planner

/** The few server-side texts of the planner (ADR 0021 section 10, R5: clients render their own words for FALLBACK). */
object Words {
    fun kind(kind: PlannedKind, language: String): String = if (language == "en") {
        when (kind) {
            PlannedKind.STRENGTH -> "Strength"
            PlannedKind.RUN -> "Run"
            PlannedKind.BASKETBALL -> "Basketball"
            PlannedKind.YOGA -> "Yoga"
            PlannedKind.CYCLING -> "Cycling"
            PlannedKind.WALK -> "Walk"
            PlannedKind.MOBILITY -> "Mobility"
            PlannedKind.SWIM -> "Swim"
            PlannedKind.OTHER -> "Other"
        }
    } else {
        when (kind) {
            PlannedKind.STRENGTH -> "Kracht"
            PlannedKind.RUN -> "Hardlopen"
            PlannedKind.BASKETBALL -> "Basketbal"
            PlannedKind.YOGA -> "Yoga"
            PlannedKind.CYCLING -> "Fietsen"
            PlannedKind.WALK -> "Wandelen"
            PlannedKind.MOBILITY -> "Rekken en losmaken"
            PlannedKind.SWIM -> "Zwemmen"
            PlannedKind.OTHER -> "Anders"
        }
    }

    fun fallbackFocus(language: String): String =
        if (language == "en") "Your fixed sessions, filled in with what you usually do." else "Je vaste trainingen, aangevuld met wat je meestal doet."

    fun proposalWhy(trigger: ProposalTrigger, language: String): String = if (language == "en") {
        when (trigger) {
            ProposalTrigger.T1 -> "Today's call is easier than what was planned."
            ProposalTrigger.T2 -> "Something is in your calendar at this time now."
            ProposalTrigger.T3 -> "You said your energy is low today."
            ProposalTrigger.T4 -> "A spot you reported needs gentler movement now."
            ProposalTrigger.CHAT -> "The coach suggested this in your conversation."
            ProposalTrigger.USER -> ""
        }
    } else {
        when (trigger) {
            ProposalTrigger.T1 -> "Je advies vandaag is rustiger dan wat er gepland stond."
            ProposalTrigger.T2 -> "Er staat nu iets in je agenda op dit tijdstip."
            ProposalTrigger.T3 -> "Je gaf vandaag aan weinig energie te hebben."
            ProposalTrigger.T4 -> "Een plek die je meldde, heeft nu rustiger bewegen nodig."
            ProposalTrigger.CHAT -> "De coach stelde dit voor in jullie gesprek."
            ProposalTrigger.USER -> ""
        }
    }

    /** ADR 0025 A14.1: what the person sees when a reply held nothing but claims of a change that no card backs (never itself a claim). */
    fun chatNoClaim(language: String): String =
        if (language == "en") "Nothing has happened yet. Tell me what you want to keep, and I will make a card for it."
        else "Er is nog niets gebeurd. Vertel me wat je wilt vastleggen, dan maak ik er een kaart van."

    /** The `TOOL_LIMIT` reply of the chat (ADR 0021 R5); clients render their own words and ignore it. */
    fun chatToolLimit(language: String): String =
        if (language == "en") "That was too much at once. Could you ask one thing at a time?" else "Dat werd te veel tegelijk. Vraag je het in stukjes?"
}
