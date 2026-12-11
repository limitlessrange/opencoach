-- ADR 0021 R39: an optional backup model on the user's own connection (same provider, base URL and key as `model`; R16).
-- NULL = no backup. The table keeps its V17 row-level-security policy and its R14 grants (a column added to a table keeps
-- both; afterMigrate.sql re-applies the grants on every start).

ALTER TABLE coach_connection ADD COLUMN fallback_model text;

GRANT SELECT, INSERT, UPDATE, DELETE ON coach_connection TO garmincoach_app;
