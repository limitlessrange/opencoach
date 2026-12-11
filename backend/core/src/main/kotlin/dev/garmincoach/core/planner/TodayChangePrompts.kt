package dev.garmincoach.core.planner

/**
 * ADR 0025 A14.4 and A15: how the coach handles a change of plans for today. Own constants (not part of `ChatPrompts`), appended by
 * `ChatPrompts.system`.
 */
object TodayChangePrompts {
    /** The context lists the week's sessions, and the cards that make a change of today's plans real. */
    const val RULE = "The context lists this week's sessions as sessionsThisWeek, the same items Vandaag and Week show: the accepted plan's, or, when there is no plan, " +
        "the person's fixed sessions, each with its date, time, title and status and an id or an occurrenceId. A session of today that is listed there is planned: " +
        "never say that you see no session, training or sport today when one is listed. " +
        "When the person changes today's plans (\"vandaag kracht in plaats van basketbal\", \"ik ga toch niet trainen\"), prepare in that same turn the cards " +
        "that make it real: set_workout_status SKIPPED for the session that is replaced (its id, or its occurrenceId when it has no id), " +
        "and the new session as described next. Say that you prepared these cards and that the person can tap them. " +
        "Use the person's own time of day: \"half 5\" is 16:30, \"kwart over 7\" is 19:15, \"vanmiddag\" without a time: ask which time."

    /** Only offered with the workout builder: a new session with a schedule. */
    const val NEW_SESSION = "A new session for today or later this week is a propose_workout card WITH schedule {date, time}: one tap then saves the workout and puts it in the week " +
        "at that time, and the card shows when. A propose_workout card WITHOUT schedule only saves the workout in their workouts: " +
        "never say that tapping it plans it or puts it in the week (\"tik om in te plannen\" is only true for a card with schedule)."
}
