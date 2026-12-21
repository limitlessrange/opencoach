-- ADR 0023 section 9: the kind of training a phone-calendar event names ("YOGA"), never its title.
-- NULL = plain busy. Only device pushes set it; ICS feeds never do. The names are the PlannedKind names.
ALTER TABLE calendar_busy
    ADD COLUMN sport text NULL
        CONSTRAINT calendar_busy_sport_check CHECK (sport IN
            ('YOGA', 'MOBILITY', 'RUN', 'STRENGTH', 'CYCLING', 'SWIM', 'WALK', 'BASKETBALL', 'OTHER'));
