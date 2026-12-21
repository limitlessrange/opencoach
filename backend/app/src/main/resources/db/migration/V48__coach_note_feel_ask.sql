-- ADR 0027 N6 (backlog batch 9 U-5): the daily note asks "how did it go" about one recent workout, once. The activity it asked about is
-- recorded on the note, so that no later note (another part of the day, another day inside the 2-day window) asks about it again.
-- Nullable, no default, no backfill: an existing note asked nothing, and a FAILED note records none. No foreign key: the activity key is
-- (user_id, activity_id) and both rows go with the user. RLS and grants are those of the table.
ALTER TABLE coach_daily_note ADD COLUMN feel_ask_activity_id bigint;
