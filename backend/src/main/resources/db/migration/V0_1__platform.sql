-- Platform tables (DB-01). Version 0.1 runs before V1__store_and_staff.sql (DB-04).
-- Neither table holds shop data, so neither has tenant_id or row-level security: only the platform
-- code reads them, never a request.

-- The outbox behind domain events (CORE-12, ADR-007): Spring Modulith's event publication
-- registry, schema version 2 as Spring Modulith 2.2 ships it (schemas/v2/schema-postgresql.sql in
-- spring-modulith-events-jdbc). One row per listener that still owes an event; a handled one is
-- deleted (completion-mode: delete).
create table event_publication (
    id uuid not null primary key,
    listener_id text not null,
    event_type text not null,
    serialized_event text not null,
    publication_date timestamptz not null,
    completion_date timestamptz,
    status text,
    completion_attempts int,
    last_resubmission_date timestamptz
);
create index event_publication_serialized_event_hash_idx on event_publication using hash (serialized_event);
create index event_publication_by_completion_date_idx on event_publication (completion_date);

-- Locks of scheduled jobs (CORE-13, ShedLock): one row per job, held by the instance running it.
-- Times come from the database's clock (usingDbTime).
create table shedlock (
    name varchar(64) not null primary key,
    lock_until timestamptz not null,
    locked_at timestamptz not null,
    locked_by varchar(255) not null
);
