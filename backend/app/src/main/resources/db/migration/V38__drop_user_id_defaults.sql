-- ADR 0019 U19.2 (Z3): drop the staging default on user_id. V13 gave the 28 tables of V1-V11
-- `DEFAULT NULLIF(current_setting('garmincoach.user_id', true), '')::bigint` (U15) so owner tooling and the stub seeds could
-- leave user_id out; they name it now, as every SQL string in app/persistence already does (the U14 hygiene test). An insert
-- that forgets user_id now fails on NOT NULL instead of taking whatever the connection setting holds.
-- Generic over the catalog: whichever public table still has a default on user_id loses it (the later tables never had one).
DO $$
DECLARE
    t text;
BEGIN
    FOR t IN
        SELECT c.table_name
        FROM information_schema.columns c
        JOIN information_schema.tables tb ON tb.table_schema = c.table_schema AND tb.table_name = c.table_name
        WHERE c.table_schema = 'public' AND c.column_name = 'user_id' AND c.column_default IS NOT NULL
          AND tb.table_type = 'BASE TABLE'
        ORDER BY c.table_name
    LOOP
        EXECUTE format('ALTER TABLE public.%I ALTER COLUMN user_id DROP DEFAULT', t);
    END LOOP;
END $$;
