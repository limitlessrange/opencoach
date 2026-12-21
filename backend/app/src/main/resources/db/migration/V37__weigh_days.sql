-- ADR 0022 F25 (design D80) and ADR 0031 A6: planned weigh days.
-- coach_profile.weigh_days holds the ISO weekdays (1 = Monday ... 7 = Sunday) on which the person plans to weigh; empty = no
-- plan. The app stores them distinct and sorted. Week shows them, T2 reminds on them (plan mode). No new table: the column keeps
-- the table's row-level-security policy and grants.
ALTER TABLE coach_profile
    ADD COLUMN weigh_days smallint[] NOT NULL DEFAULT '{}'
        CONSTRAINT coach_profile_weigh_days_check CHECK (
            weigh_days <@ ARRAY[1, 2, 3, 4, 5, 6, 7]::smallint[] AND cardinality(weigh_days) <= 7
        );

-- F25.3 (D80 R-1): notification_settings.weigh_day is retired. A stored weekly reminder on a fixed day becomes a weigh plan of
-- that one day, only when the profile has no weigh days yet. A person without a profile row gets one (every other column at
-- its default, which reads exactly like the missing row did). Every two weeks on a day loses the day (D80: accepted); "any
-- day" (0) and a computed default (NULL) have nothing to carry over.
INSERT INTO coach_profile (user_id, weigh_days, updated_at)
SELECT n.user_id, ARRAY[n.weigh_day]::smallint[], now()
FROM notification_settings n
WHERE n.weigh_cadence = 'WEEKLY' AND n.weigh_day BETWEEN 1 AND 7
ON CONFLICT (user_id) DO UPDATE SET weigh_days = EXCLUDED.weigh_days, updated_at = EXCLUDED.updated_at
WHERE coach_profile.weigh_days = '{}';

ALTER TABLE notification_settings DROP COLUMN weigh_day;
