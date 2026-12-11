package dev.garmincoach.core.sync

/**
 * One independently tracked stream of Garmin data. Each stream has its own [SyncState] row.
 *
 * [maxChunkDays] is the largest date range sent in a single request (Garmin's per-endpoint limit,
 * or a conservative value where Garmin documents none).
 *
 * [minBackfillDays] is the least history the initial import of a RANGE or PER_DAY stream fetches, whatever
 * `SyncSettings.backfillDays` (RANGE) or `perDayBackfillDays` (PER_DAY) says (0 = no minimum): weight needs a year, one
 * cheap request per month; the food log needs 120 days for the expenditure estimate, one request per day.
 */
enum class SyncStream(val kind: Kind, val maxChunkDays: Int, val minBackfillDays: Int = 0) {
    DAILY_SUMMARY(Kind.RANGE, 365),
    SLEEP(Kind.RANGE, 31),
    HRV(Kind.RANGE, 28), // no documented limit; conservative
    BODY_BATTERY(Kind.RANGE, 31),
    STRESS(Kind.RANGE, 28),
    VO2_MAX(Kind.RANGE, 31), // no documented limit; conservative
    DAILY_HEART_RATE(Kind.PER_DAY, 1),
    ACTIVITIES(Kind.RANGE, 31), // search is paged within each chunk
    FITNESS_AGE(Kind.SNAPSHOT, 1),
    HEART_RATE_ZONES(Kind.SNAPSHOT, 1),
    WEIGHT(Kind.RANGE, 31, minBackfillDays = 365), // ADR 0021 section 7
    WEIGHT_GOAL(Kind.SNAPSHOT, 1),
    FOOD_LOG(Kind.PER_DAY, 1, minBackfillDays = 120), // ADR 0022 section 4: one request per day
    ;

    enum class Kind {
        /** One request covers up to [maxChunkDays] days. */
        RANGE,

        /** One request per calendar day: expensive, so backfilled over a shorter window. */
        PER_DAY,

        /** "Current value" endpoints: fetched once per run for today, never backfilled. */
        SNAPSHOT,
    }
}
