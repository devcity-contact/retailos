-- Database roles (DB-02, ../Doc/data-model.html#rls, ../Doc/security.html#tenant-isolation).
--
--   owner               whoever runs the migrations (retailos_migrator in staging and production,
--                       DEPL-03). It owns every table, so only it changes the schema.
--   retailos_app        the application at run time: reads and writes rows, never the schema. It
--                       owns nothing and can't bypass row-level security, so the tenant policies
--                       (INV-01) always apply to it.
--   retailos_reporting  read-only, for reports; row-level security applies to it too.
--
-- Both are created without LOGIN: a role that can log in needs a password, which is a secret and
-- never in a migration. Deploying gives a login to the role it needs (DEPL-03). Roles belong to the
-- whole PostgreSQL server, so they are created only if missing.

do $$
begin
    if not exists (select from pg_roles where rolname = 'retailos_app') then
        create role retailos_app nologin nosuperuser nocreatedb nocreaterole nobypassrls;
    end if;
    if not exists (select from pg_roles where rolname = 'retailos_reporting') then
        create role retailos_reporting nologin nosuperuser nocreatedb nocreaterole nobypassrls;
    end if;
end
$$;

-- Nobody but the owner creates objects in the schema (PostgreSQL 15+ already says so; this makes
-- it true however the database was created).
revoke create on schema public from public;
grant usage on schema public to retailos_app, retailos_reporting;

-- Every table, sequence and function the owner creates from now on gets the same grants, so a
-- new migration doesn't have to remember them. Tables whose rows are facts take UPDATE and DELETE
-- back from retailos_app in the migration that creates them (INV-02, INV-04, INV-09; DB-09).
alter default privileges in schema public
    grant select, insert, update, delete on tables to retailos_app;
alter default privileges in schema public
    grant usage, select on sequences to retailos_app;
alter default privileges in schema public
    grant select on tables to retailos_reporting;

-- The platform tables from V0_1: the application uses both; reports use neither. They have no
-- row-level security, so the reporting role may not read them; a later platform table revokes it
-- the same way.
grant select, insert, update, delete on event_publication, shedlock to retailos_app;
revoke all on event_publication, shedlock from retailos_reporting;
