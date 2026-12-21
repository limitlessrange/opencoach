-- Design v5 "Floodlight" (ADR 0034 section 17): the colour mode and the accent theme per user, next to the large text and the start screen.
-- Same table as V50, so its RLS policy and grants stay valid. Existing rows get SYSTEM / VOLT.
ALTER TABLE user_display
    ADD COLUMN colour_mode text NOT NULL DEFAULT 'SYSTEM' CHECK (colour_mode IN ('SYSTEM', 'DARK', 'LIGHT')),
    ADD COLUMN accent text NOT NULL DEFAULT 'VOLT' CHECK (accent IN ('VOLT', 'FLARE', 'PULSE'));
