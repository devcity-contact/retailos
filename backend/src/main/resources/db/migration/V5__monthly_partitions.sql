-- contract migration
-- DB-10 (../Doc/data-model.html#partitioning): the large fact tables are split by month, and the
-- application keeps the months ahead itself.
--
-- Why this is a contract migration: V1 and V3 created audit_log and stock_movement unpartitioned,
-- but the data model partitions both by month, and partitioning a filled table later means copying
-- every row. Both tables are still empty and no deployed database has them (staging deploys are
-- off), so they are dropped and created again, partitioned, with the same columns, checks and
-- rights. stock_exception's link to a movement gains the movement's time, because a key on a
-- partitioned table includes its partition key. V4's create_month_partition is replaced.
--
-- Partitioned by month:
--   sale, sale_line, payment   on business_date (V4)
--   stock_movement             on occurred_at, in UTC months
--   audit_log                  on created_at, in UTC months: the server's clock, never a
--                              register's, so entries never land in a far month by mistake

-- ---- Keeping months ahead --------------------------------------------------------------------

drop function create_month_partition(regclass, date);

-- Creates the partition of a monthly-partitioned table for the month containing the given day.
-- Returns 'created', 'exists', or 'blocked' when the default partition already holds rows for that
-- month: PostgreSQL can't create the month then, and moving the rows out would mean detaching the
-- default partition, which it refuses while other rows (a receipt number, a line) point into it.
-- Those rows stay in the default partition, where they are read and written as usual.
--
-- SECURITY DEFINER: it runs as the schema's owner, because retailos_app can't create tables (DB-02).
-- It only ever creates a month of one of the five tables below, and gives the application and
-- reporting roles no rights on it: they reach the rows through the parent, where the privileges
-- and the row-level security policy apply (a partition has no policy of its own).
create function ensure_month_partition(parent regclass, day date) returns text
    language plpgsql
    security definer
    set search_path = pg_catalog, public
as $$
declare
    first_day  date := date_trunc('month', day)::date;
    next_day   date := (date_trunc('month', day) + interval '1 month')::date;
    part_name  text;
    key_column text;
    key_type   regtype;
    lower      text;
    upper      text;
    blocking   boolean;
begin
    if parent::text not in ('sale', 'sale_line', 'payment', 'stock_movement', 'audit_log') then
        raise exception '% is not partitioned by month', parent;
    end if;
    part_name := format('%s_y%sm%s', parent, to_char(first_day, 'YYYY'), to_char(first_day, 'MM'));
    -- Always in public: with pg_catalog first on the search path, an unqualified name would be
    -- created in pg_catalog, which PostgreSQL refuses.
    if to_regclass('public.' || quote_ident(part_name)) is not null then
        return 'exists';
    end if;

    select a.attname::text, a.atttypid::regtype into key_column, key_type
      from pg_partitioned_table p
      join pg_attribute a on a.attrelid = p.partrelid and a.attnum = p.partattrs[0]
     where p.partrelid = parent;
    if key_type = 'timestamp with time zone'::regtype then
        -- A month in UTC, whatever the session's time zone.
        lower := format('%L', first_day::timestamp at time zone 'UTC');
        upper := format('%L', next_day::timestamp at time zone 'UTC');
    else
        lower := format('%L', first_day);
        upper := format('%L', next_day);
    end if;

    execute format('select exists (select from public.%I where %I >= %s and %I < %s)',
                   parent::text || '_default', key_column, lower, key_column, upper)
        into blocking;
    if blocking then
        return 'blocked';
    end if;

    execute format('create table public.%I partition of %s for values from (%s) to (%s)',
                   part_name, parent, lower, upper);
    execute format('revoke all on public.%I from retailos_app, retailos_reporting', part_name);
    return 'created';
end
$$;

-- Every monthly-partitioned table, from this month to the given number of months ahead: what the
-- daily job calls (PartitionMaintenanceJob). Safe to run again.
create function ensure_partitions_ahead(months int)
    returns table (parent text, month date, result text)
    language plpgsql
    security definer
    set search_path = pg_catalog, public
as $$
declare
    t text;
    m date;
begin
    if months < 0 or months > 24 then
        raise exception 'months ahead must be 0 to 24, not %', months;
    end if;
    foreach t in array array['sale', 'sale_line', 'payment', 'stock_movement', 'audit_log']
    loop
        for m in
            select generate_series(date_trunc('month', current_date),
                                   date_trunc('month', current_date) + make_interval(0, months),
                                   interval '1 month')::date
        loop
            parent := t;
            month := m;
            result := ensure_month_partition(t::regclass, m);
            return next;
        end loop;
    end loop;
end
$$;

revoke execute on function ensure_month_partition(regclass, date) from public;
revoke execute on function ensure_partitions_ahead(int) from public;
grant execute on function ensure_partitions_ahead(int) to retailos_app;

-- ---- stock_exception: its link to a movement carries the movement's time ---------------------

alter table stock_exception drop constraint stock_exception_tenant_id_movement_id_fkey;
alter table stock_exception add column movement_occurred_at timestamptz;
-- Both or neither, or the foreign key would be skipped.
alter table stock_exception
    add constraint stock_exception_movement_time_check
    check ((movement_id is null) = (movement_occurred_at is null));

-- ---- The stock ledger, partitioned (INV-04) --------------------------------------------------

drop table stock_movement;

create table stock_movement (
    id           uuid not null default uuidv7(),
    -- Order of movements, for the nightly rebuild of the balances and for reports.
    seq          bigint generated always as identity,
    tenant_id    uuid not null,
    batch_id     uuid not null,
    -- Copied from the batch for fast reports.
    location_id  uuid not null,
    sku_id       uuid not null,
    type         text not null check (type in (
                     'RECEIPT', 'SALE', 'RETURN', 'ADJUST_IN', 'ADJUST_OUT', 'COUNT_CORRECTION',
                     'TRANSFER_OUT', 'TRANSFER_IN', 'SUPPLIER_RETURN', 'WRITE_OFF_EXPIRED')),
    -- Signed, in base units: stock in is positive, stock out negative, a count either.
    qty          numeric(14,3) not null check (qty <> 0),
    unit_cost    numeric(19,4) not null check (unit_cost >= 0),
    -- The sale, receipt, adjustment, count or transfer that caused it.
    ref_type     text not null check (ref_type ~ '^[A-Z][A-Z_]*$'),
    ref_id       uuid not null,
    -- Damaged, expired write-off ...; required for an adjustment.
    reason_code  text,
    -- Also the partition key.
    occurred_at  timestamptz not null,
    created_at   timestamptz not null default now(),
    created_by   uuid not null,
    primary key (id, occurred_at),
    unique (tenant_id, id, occurred_at),
    foreign key (tenant_id, batch_id) references batch (tenant_id, id),
    foreign key (tenant_id, location_id) references stock_location (tenant_id, id),
    foreign key (tenant_id, sku_id) references sku (tenant_id, id),
    check (case
               when type in ('RECEIPT', 'RETURN', 'ADJUST_IN', 'TRANSFER_IN') then qty > 0
               when type in ('SALE', 'ADJUST_OUT', 'TRANSFER_OUT', 'SUPPLIER_RETURN',
                             'WRITE_OFF_EXPIRED') then qty < 0
               else true
           end),
    check (type not in ('ADJUST_IN', 'ADJUST_OUT') or reason_code is not null)
) partition by range (occurred_at);
create index stock_movement_by_batch on stock_movement (tenant_id, batch_id, seq);
create index stock_movement_by_ref on stock_movement (tenant_id, ref_type, ref_id);

alter table stock_exception
    add constraint stock_exception_movement_fkey
    foreign key (tenant_id, movement_id, movement_occurred_at)
    references stock_movement (tenant_id, id, occurred_at);

-- ---- The audit trail, partitioned (INV-09) ---------------------------------------------------

drop table audit_log;

create table audit_log (
    -- Order of entries; each one's hash covers the one before (AUDT-02).
    seq          bigint generated always as identity,
    tenant_id    uuid not null references tenant (id),
    occurred_at  timestamptz not null,
    -- Who did it (empty for the system), who approved it, from which device.
    actor_id     uuid,
    approver_id  uuid,
    device_id    uuid,
    action       text not null,
    entity       text not null,
    entity_id    uuid,
    before       jsonb,
    after        jsonb,
    reason       text,
    prev_hash    bytea,
    hash         bytea not null,
    -- Also the partition key: the server's clock.
    created_at   timestamptz not null default now(),
    created_by   uuid,
    primary key (seq, created_at)
) partition by range (created_at);
create index audit_log_by_entity on audit_log (tenant_id, entity, entity_id);
create index audit_log_by_time on audit_log (tenant_id, created_at);

-- ---- Rights and row-level security, as before ------------------------------------------------

-- Append-only: the application adds and reads, never changes or removes (INV-04, INV-09, DB-09).
revoke update, delete, truncate on stock_movement, audit_log from retailos_app;

do $$
declare
    t     text;
    month date;
begin
    foreach t in array array['stock_movement', 'audit_log']
    loop
        execute format('alter table %I enable row level security', t);
        execute format('alter table %I force row level security', t);
        execute format(
            'create policy tenant_isolation on %I'
            ' using (tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid)'
            ' with check (tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid)', t);

        -- A default partition, so a row with an unexpected time is stored, not refused, and the
        -- months around now, as V4 made for the sales tables.
        execute format('create table %I partition of %I default', t || '_default', t);
        execute format('revoke all on %I from retailos_app, retailos_reporting', t || '_default');
        for month in
            select generate_series(date_trunc('month', current_date) - interval '1 month',
                                   date_trunc('month', current_date) + interval '3 months',
                                   interval '1 month')::date
        loop
            perform ensure_month_partition(t::regclass, month);
        end loop;
    end loop;
end
$$;
