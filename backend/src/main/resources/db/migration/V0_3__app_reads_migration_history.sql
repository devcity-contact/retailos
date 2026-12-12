-- The application checks on start that the database has every migration of its release, and no
-- changed one (DEPL-03): Flyway's validate, as retailos_app, reads the migration history. Reading
-- only: the migration step, as the owner, is the only one that writes it.
grant select on flyway_schema_history to retailos_app;
