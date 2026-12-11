-- ADR 0019 U3/U16: the app role and its grants, (re)applied by Flyway after every migrate, so on every start, as the
-- migrating owner. V13 did this once; a database restored with pg_dump into a new cluster has no role (roles are
-- cluster-wide and not in the dump), and V13 never runs again there. Idempotent: safe on every start and in a cluster
-- where another database already created the role.

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'garmincoach_app') THEN
        BEGIN
            CREATE ROLE garmincoach_app NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;
        EXCEPTION WHEN duplicate_object OR unique_violation THEN
            NULL; -- created by another database of the same cluster in the meantime
        END;
    END IF;
    -- The owner's pool runs SET ROLE garmincoach_app on every checkout. A superuser may always; a CREATEROLE login
    -- (PG16+) only has ADMIN OPTION on a role it created, so it grants itself membership WITH SET.
    IF NOT pg_has_role(current_user, 'garmincoach_app', 'SET') THEN
        EXECUTE format('GRANT garmincoach_app TO %I WITH SET TRUE', current_user);
    END IF;
END $$;

-- Rows only: no TRUNCATE, no DDL, and nothing on Flyway's own history table.
DO $$
DECLARE
    t text;
BEGIN
    FOR t IN SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history' LOOP
        EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON public.%I TO garmincoach_app', t);
    END LOOP;
END $$;
REVOKE ALL ON public.flyway_schema_history FROM garmincoach_app;

GRANT USAGE ON SCHEMA public TO garmincoach_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO garmincoach_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO garmincoach_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO garmincoach_app;
