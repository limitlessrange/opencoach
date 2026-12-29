-- V74 (ADR 0035 section 11.6, ADR 0031 section 14, issue #245): T7, the evening reminder of the day's check.
--
-- notification_settings.type_day_check: the answer to "an evening reminder?". NULL = NOT ASKED (never a reminder; not the same as false), true = yes,
-- false = no. A row that exists keeps NULL.
-- notification_sent: the ledger accepts type 'DAY_CHECK' (subject 'day:<local date>', once a date). V52 gave the type check a name, so it is dropped by
-- that name; the replacement keeps the name and every earlier type.

ALTER TABLE notification_settings ADD COLUMN type_day_check boolean NULL;

ALTER TABLE notification_sent DROP CONSTRAINT notification_sent_type_check;

ALTER TABLE notification_sent
    ADD CONSTRAINT notification_sent_type_check
    CHECK (type IN ('ENERGY_LOW', 'GARMIN', 'WORKOUT', 'BODY_CHECK', 'WEIGH_IN', 'WEEK', 'DAY_CHECK'));
