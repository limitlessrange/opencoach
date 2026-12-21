-- V52 (ADR 0034 sections 7 and 9): the low-energy push T6.
--
-- notification_settings.type_energy_low: the T6 switch. NULL = the default, on (for a person with Energie on; the scope holds it otherwise).
-- notification_sent: the ledger accepts type 'ENERGY_LOW' (subject 'low:<local date>', once a day). V36 created the type check unnamed, so the
-- name is looked up here by its definition (it mentions the type list) instead of being assumed; the replacement gets an explicit name.

ALTER TABLE notification_settings ADD COLUMN type_energy_low boolean NULL;

DO $$
DECLARE
    old_check text;
BEGIN
    FOR old_check IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'notification_sent'::regclass
          AND contype = 'c'
          AND pg_get_constraintdef(oid) LIKE '%WEEK%'
    LOOP
        EXECUTE format('ALTER TABLE notification_sent DROP CONSTRAINT %I', old_check);
    END LOOP;
END
$$;

ALTER TABLE notification_sent
    ADD CONSTRAINT notification_sent_type_check
    CHECK (type IN ('ENERGY_LOW', 'GARMIN', 'WORKOUT', 'BODY_CHECK', 'WEIGH_IN', 'WEEK'));
