package dev.opencoach.app.account

/**
 * What the nightly job does with one table (ADR 0049 section 2.2): the third column of [OwnTable]. It is the ONE source of the job: a table the
 * job deletes from stands here with the date it goes by, and a table without a choice cannot be added (`OwnTablesTest`).
 */
sealed interface Retention {
    /** The job never touches it: the person's settings, goals, templates, connections and the bookkeeping of the sync. */
    data object Never : Retention

    /** Has a period of its own already (a daily note 14 days, model usage 90, feedback 30, calendar busy blocks): another job removes it. */
    data object OwnPeriod : Retention

    /** Goes with [parent] by the foreign key's `ON DELETE CASCADE`; the job never names it (a test seeds a child and checks that it went). */
    data class Child(val parent: String) : Retention

    /** The "history" choice: a row goes when its [date] lies before the first day kept. */
    data class History(val date: HistoryDate) : Retention

    /** The "chats" choice: a message goes when its instant [column] lies before the start of the first day kept, in the server's zone. */
    data class Chats(val column: String) : Retention
}

/** The date a history row goes by. */
sealed interface HistoryDate {
    /** A `date` column: the row goes when it is before the first day kept. */
    data class Day(val column: String) : HistoryDate

    /** A `timestamptz` column: the row goes when it is before the start of the first day kept in the server's zone. */
    data class Moment(val column: String) : HistoryDate

    /** `activity`: `start_time_local::date`, else `start_time` in the zone; an activity with neither stays (its file, heart rate, route and sets go with it). */
    data object ActivityStart : HistoryDate

    /** `week_plan`: only when the whole week (`week_start` + 6 days) is before the first day kept. */
    data object WholeWeek : HistoryDate

    /** `body_log` by `calendar_date`, except the rows of a spot that is still open, from its `since` on (`BodyEpisodes.of(rows, today).openToday`). */
    data object OpenSpot : HistoryDate
}
