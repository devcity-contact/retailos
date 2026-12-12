-- Step 1 of the database build order: store and staff (DB-04, ../Doc/data-model.html#db-build-order,
-- ../Doc/data-dictionary.html). Who the business is, where it sells, who works there, which devices
-- may sell, every shift, the audit trail and the sync bookkeeping. Every later area points back here.
--
-- Conventions (data-model.html#conventions, checked by SchemaConventionsIT):
--   ids        uuid, default uuidv7(); register-made facts send their own (INV-05)
--   tenant     tenant_id on every table; child rows point to (tenant_id, id) of their parent, so a
--              row can never belong to one shop and point into another's data, whatever RLS sees
--   money      numeric(19,4); times timestamptz (INV-03, INV-15)
--   audit      created_at and created_by everywhere; updated_at, updated_by and version on rows
--              that change; archived_at on master data, which is never deleted
--   enums      text with a CHECK
--   security   row-level security, forced, on every table, at the end of this script (INV-01)

-- ---- The business ---------------------------------------------------------------------------

create table tenant (
    id               uuid primary key default uuidv7(),
    name             text not null,
    vat_number       text,
    status           text not null default 'TRIAL'
                     check (status in ('TRIAL', 'ACTIVE', 'GRACE', 'LOCKED', 'SUSPENDED')),
    plan             text not null default 'LITE'
                     check (plan in ('LITE', 'STARTER', 'BUSINESS', 'ENTERPRISE')),
    paid_until       date,
    extra_registers  int not null default 0 check (extra_registers >= 0),
    timezone         text not null default 'Asia/Colombo',
    created_at       timestamptz not null default now(),
    created_by       uuid,
    updated_at       timestamptz,
    updated_by       uuid,
    version          bigint not null default 0
);

create table tenant_module (
    tenant_id   uuid not null references tenant (id),
    module_key  text not null check (module_key ~ '^[A-Z][A-Z0-9_]*$'),
    enabled     boolean not null default false,
    created_at  timestamptz not null default now(),
    created_by  uuid,
    updated_at  timestamptz,
    updated_by  uuid,
    version     bigint not null default 0,
    primary key (tenant_id, module_key)
);

-- ---- Where it sells ---------------------------------------------------------------------------

create table branch (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null references tenant (id),
    -- Part of every receipt number, so it never changes after the first sale (INV-06).
    code         text not null check (code ~ '^[A-Z0-9]{2,12}$'),
    name         text not null,
    address      text,
    archived_at  timestamptz,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    unique (tenant_id, id),
    unique (tenant_id, code)
);

create table register (
    id                uuid primary key default uuidv7(),
    tenant_id         uuid not null,
    branch_id         uuid not null,
    code              text not null check (code ~ '^[A-Z0-9]{2,12}$'),
    -- The last receipt number the server has seen from this register; numbers are gap-free per
    -- register (INV-06, BR-10).
    last_receipt_seq  bigint not null default 0 check (last_receipt_seq >= 0),
    archived_at       timestamptz,
    created_at        timestamptz not null default now(),
    created_by        uuid,
    updated_at        timestamptz,
    updated_by        uuid,
    version           bigint not null default 0,
    unique (tenant_id, id),
    unique (tenant_id, branch_id, code),
    foreign key (tenant_id, branch_id) references branch (tenant_id, id)
);

-- ---- Who works there --------------------------------------------------------------------------

create table app_user (
    id             uuid primary key default uuidv7(),
    tenant_id      uuid not null references tenant (id),
    full_name      text not null,
    -- Back-office sign-in (owner, managers, accountant); cashiers may have only a PIN.
    email          text,
    -- Never the password or the PIN itself (AUTN-01, AUTN-16).
    password_hash  text,
    pin_hash       text,
    mfa_enabled    boolean not null default false,
    -- Turning an account off signs the person out everywhere.
    active         boolean not null default true,
    -- Raised to invalidate every token issued before (AUTN-12).
    token_version  int not null default 0,
    archived_at    timestamptz,
    created_at     timestamptz not null default now(),
    created_by     uuid,
    updated_at     timestamptz,
    updated_by     uuid,
    version        bigint not null default 0,
    unique (tenant_id, id)
);
create unique index app_user_email_per_tenant on app_user (tenant_id, lower(email))
    where email is not null;

create table role (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null references tenant (id),
    name         text not null,
    -- Owner, Manager, Cashier, Stock keeper, Pharmacist, Accountant: copied, never edited.
    builtin      boolean not null default false,
    archived_at  timestamptz,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    unique (tenant_id, id),
    unique (tenant_id, name)
);

create table role_permission (
    tenant_id   uuid not null,
    role_id     uuid not null,
    -- A key from the permission catalog in code (AUTZ-01), e.g. sale.discount.override.
    permission  text not null check (permission ~ '^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$'),
    created_at  timestamptz not null default now(),
    created_by  uuid,
    primary key (tenant_id, role_id, permission),
    foreign key (tenant_id, role_id) references role (tenant_id, id) on delete cascade
);

create table user_role (
    id          uuid primary key default uuidv7(),
    tenant_id   uuid not null,
    user_id     uuid not null,
    role_id     uuid not null,
    -- Empty means every branch; a branch manager approves nothing in another branch.
    branch_id   uuid,
    created_at  timestamptz not null default now(),
    created_by  uuid,
    unique nulls not distinct (tenant_id, user_id, role_id, branch_id),
    foreign key (tenant_id, user_id) references app_user (tenant_id, id),
    foreign key (tenant_id, role_id) references role (tenant_id, id),
    foreign key (tenant_id, branch_id) references branch (tenant_id, id)
);

create table refresh_token (
    id          uuid primary key default uuidv7(),
    tenant_id   uuid not null,
    user_id     uuid not null,
    -- Every token from one sign-in; reusing a replaced one revokes the whole family (AUTN-09).
    family_id   uuid not null,
    -- A hash of the token, never the token.
    token_hash  text not null unique,
    expires_at  timestamptz not null,
    revoked_at  timestamptz,
    created_at  timestamptz not null default now(),
    created_by  uuid,
    foreign key (tenant_id, user_id) references app_user (tenant_id, id)
);
create index refresh_token_by_user on refresh_token (tenant_id, user_id);
create index refresh_token_by_family on refresh_token (tenant_id, family_id);

-- ---- Devices that may sell --------------------------------------------------------------------

create table device (
    id            uuid primary key default uuidv7(),
    tenant_id     uuid not null,
    register_id   uuid not null,
    platform      text not null check (platform in ('WINDOWS', 'ANDROID')),
    app_version   text,
    -- Signs the device's requests (DEVC-04).
    public_key    text not null,
    -- A LOCKED device stops selling at its next contact; a replaced one is RETIRED (PUSH-09).
    status        text not null default 'ACTIVE' check (status in ('ACTIVE', 'LOCKED', 'RETIRED')),
    last_seen_at  timestamptz,
    created_at    timestamptz not null default now(),
    created_by    uuid,
    updated_at    timestamptz,
    updated_by    uuid,
    version       bigint not null default 0,
    unique (tenant_id, id),
    foreign key (tenant_id, register_id) references register (tenant_id, id)
);
-- A register has at most one device at a time; a retired one makes room for its replacement.
create unique index device_one_per_register on device (tenant_id, register_id)
    where status <> 'RETIRED';

create table device_enrollment (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null,
    register_id  uuid not null,
    -- The one-time code is never stored, only its hash.
    code_hash    text not null unique,
    expires_at   timestamptz not null,
    used_at      timestamptz,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    foreign key (tenant_id, register_id) references register (tenant_id, id)
);
create index device_enrollment_by_register on device_enrollment (tenant_id, register_id);

create table device_heartbeat (
    id              uuid primary key default uuidv7(),
    tenant_id       uuid not null,
    device_id       uuid not null,
    at              timestamptz not null,
    app_version     text,
    -- Sales waiting on the register to be sent.
    queue_depth     int not null default 0 check (queue_depth >= 0),
    printer_status  text check (printer_status in ('OK', 'PAPER_LOW', 'OFFLINE')),
    created_at      timestamptz not null default now(),
    created_by      uuid,
    foreign key (tenant_id, device_id) references device (tenant_id, id)
);
create index device_heartbeat_by_device on device_heartbeat (tenant_id, device_id, at desc);

-- ---- The audit trail (INV-09) -----------------------------------------------------------------

create table audit_log (
    -- Order of entries; each one's hash covers the one before (AUDT-02).
    seq          bigint generated always as identity primary key,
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
    created_at   timestamptz not null default now(),
    created_by   uuid
);
create index audit_log_by_entity on audit_log (tenant_id, entity, entity_id);
create index audit_log_by_time on audit_log (tenant_id, created_at);

-- Append-only: the application may add entries and read them, never change or remove one
-- (INV-09, DB-02). A removed or edited entry would also break the hash chain.
revoke update, delete, truncate on audit_log from retailos_app;

-- ---- Shifts and the cash drawer ---------------------------------------------------------------

create table cash_session (
    -- Made on the register when the shift opens, offline too (INV-05).
    id             uuid primary key default uuidv7(),
    tenant_id      uuid not null,
    register_id    uuid not null,
    opened_by      uuid not null,
    opened_at      timestamptz not null,
    -- The date the shift opened, in the branch's time zone: its sales stay on one day (INV-15).
    business_date  date not null,
    opening_float  numeric(19,4) not null check (opening_float >= 0),
    closed_at      timestamptz,
    closed_by      uuid,
    -- Blind count at closing, and float + cash sales - refunds +/- cash in and out.
    counted_cash   numeric(19,4),
    expected_cash  numeric(19,4),
    status         text not null default 'OPEN' check (status in ('OPEN', 'CLOSED', 'APPROVED', 'RECOUNT')),
    approved_by    uuid,
    created_at     timestamptz not null default now(),
    created_by     uuid,
    updated_at     timestamptz,
    updated_by     uuid,
    version        bigint not null default 0,
    unique (tenant_id, id),
    foreign key (tenant_id, register_id) references register (tenant_id, id),
    foreign key (tenant_id, opened_by) references app_user (tenant_id, id),
    foreign key (tenant_id, closed_by) references app_user (tenant_id, id),
    foreign key (tenant_id, approved_by) references app_user (tenant_id, id)
);
-- One open shift per register (BR-08).
create unique index cash_session_one_open_per_register on cash_session (tenant_id, register_id)
    where status = 'OPEN';

create table cash_movement (
    id               uuid primary key default uuidv7(),
    tenant_id        uuid not null,
    cash_session_id  uuid not null,
    kind             text not null check (kind in ('IN', 'OUT', 'SAFE_DROP')),
    -- Always positive; kind gives the direction.
    amount           numeric(19,4) not null check (amount > 0),
    reason           text not null check (length(trim(reason)) > 0),
    -- A manager, for cash out over the limit and for every safe drop.
    approved_by      uuid,
    occurred_at      timestamptz not null,
    created_at       timestamptz not null default now(),
    created_by       uuid,
    foreign key (tenant_id, cash_session_id) references cash_session (tenant_id, id),
    foreign key (tenant_id, approved_by) references app_user (tenant_id, id)
);
create index cash_movement_by_session on cash_movement (tenant_id, cash_session_id);

create table cash_count (
    tenant_id        uuid not null,
    cash_session_id  uuid not null,
    -- A note or coin: Rs 5,000 down to coins.
    denomination     numeric(19,4) not null check (denomination > 0),
    -- How many of them: a count of pieces, not a stock quantity.
    pieces           int not null check (pieces >= 0),
    created_at       timestamptz not null default now(),
    created_by       uuid,
    primary key (tenant_id, cash_session_id, denomination),
    foreign key (tenant_id, cash_session_id) references cash_session (tenant_id, id)
);

-- ---- Sync bookkeeping (../Doc/offline-sync.html) ----------------------------------------------

-- The ordered feed of master-data changes the registers pull (INV-12: the server wins).
create table sync_change_log (
    seq        bigint generated always as identity primary key,
    tenant_id  uuid not null references tenant (id),
    -- Empty means every branch of the tenant.
    branch_id  uuid,
    -- catalog, prices, batches, staff, taxes, settings, ext:pharmacy ...
    scope      text not null,
    entity     text not null,
    entity_id  uuid not null,
    op         text not null check (op in ('UPSERT', 'DELETE')),
    -- The new values; empty for a DELETE (a tombstone).
    payload    jsonb,
    created_at timestamptz not null default now(),
    created_by uuid,
    foreign key (tenant_id, branch_id) references branch (tenant_id, id)
);
create index sync_change_log_by_scope on sync_change_log (tenant_id, scope, seq);

-- How far each device has read the feed, per scope.
create table sync_cursor (
    tenant_id   uuid not null,
    device_id   uuid not null,
    scope       text not null,
    last_seq    bigint not null default 0 check (last_seq >= 0),
    created_at  timestamptz not null default now(),
    created_by  uuid,
    updated_at  timestamptz,
    updated_by  uuid,
    version     bigint not null default 0,
    primary key (tenant_id, device_id, scope),
    foreign key (tenant_id, device_id) references device (tenant_id, id)
);

-- One row per item a register sends, keyed by the id the register made: the same item twice gets
-- the stored reply and is counted once (INV-05).
create table sync_inbox (
    tenant_id    uuid not null,
    client_id    uuid not null,
    register_id  uuid not null,
    kind         text not null check (kind ~ '^[A-Z][A-Z_]*$'),
    result       jsonb not null,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    primary key (tenant_id, client_id),
    foreign key (tenant_id, register_id) references register (tenant_id, id)
);

-- A packed copy of a branch's catalog that a new register downloads first (PULL-03).
create table catalog_snapshot (
    id          uuid primary key default uuidv7(),
    tenant_id   uuid not null,
    branch_id   uuid not null,
    -- The change-feed position it includes.
    cursor      bigint not null check (cursor >= 0),
    -- Where it is in object storage; a short-lived signed link is made per download.
    object_key  text not null,
    created_at  timestamptz not null default now(),
    created_by  uuid,
    foreign key (tenant_id, branch_id) references branch (tenant_id, id)
);
create index catalog_snapshot_latest on catalog_snapshot (tenant_id, branch_id, cursor desc);

-- ---- Row-level security on every table (INV-01) -----------------------------------------------
-- Each transaction sets app.tenant_id (TNT-02). Without it current_setting(..., true) is null, or
-- '' on a pooled connection where an earlier transaction set it; nullif turns both into null, and
-- every policy sees nothing: a forgotten tenant fails closed, without an error. FORCE applies the
-- policies to the table's owner too; retailos_app can't bypass them (DB-02).

alter table tenant enable row level security;
alter table tenant force row level security;
create policy tenant_isolation on tenant
    using (id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (id = nullif(current_setting('app.tenant_id', true), '')::uuid);

do $$
declare
    t text;
begin
    foreach t in array array[
        'tenant_module', 'branch', 'register', 'app_user', 'role', 'role_permission', 'user_role',
        'refresh_token', 'device', 'device_enrollment', 'device_heartbeat', 'audit_log',
        'cash_session', 'cash_movement', 'cash_count', 'sync_change_log', 'sync_cursor',
        'sync_inbox', 'catalog_snapshot']
    loop
        execute format('alter table %I enable row level security', t);
        execute format('alter table %I force row level security', t);
        execute format(
            'create policy tenant_isolation on %I'
            ' using (tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid)'
            ' with check (tenant_id = nullif(current_setting(''app.tenant_id'', true), '''')::uuid)', t);
    end loop;
end
$$;
