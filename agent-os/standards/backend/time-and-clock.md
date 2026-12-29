# Time and Clock

- Inject `java.time.Clock` (one `Clock` bean in `app`). Never call `Instant.now()` / `LocalDate.now()` without it.
- Only `app/config` makes a system clock (`Clock.systemUTC()` and its siblings), for that one bean; a default argument counts too. The
  architecture tests refuse it elsewhere in `core` and `app` (`ClockRule.kt`).
- Garmin calendar dates (`calendarDate`) are local dates of the watch's zone: "today" =
  `LocalDate.now(clock.withZone(settings.zone))`, zone from `garmincoach.sync.zone`.
- Persist instants as `timestamptz`, local wall-clock times (`startTimeLocal`) as `timestamp`, days as `date`.
- `startTimeGMT` from Garmin is `yyyy-MM-dd HH:mm:ss` in UTC; parse it as UTC.
- Tests use `Clock.fixed(...)` or a mutable test clock; never sleep.
