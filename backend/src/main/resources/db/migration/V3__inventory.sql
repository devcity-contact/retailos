-- Step 3 of the database build order: inventory (DB-06, ../Doc/data-model.html#db-build-order,
-- ../Doc/data-dictionary.html). Where stock comes from and how much is left: suppliers and goods
-- receipts, stock locations, batches with expiry dates, the movement ledger and the balances it
-- feeds, stock counts and the exceptions a manager resolves. Points back to steps 1 and 2.
--
-- The same rules as V1 and V2: tenant_id on every table and child rows pointing to (tenant_id, id)
-- of their parent; uuidv7() ids; money numeric(19,4), quantities numeric(14,3) in the SKU's base
-- unit; created_* everywhere, updated_*/version on rows that change; enums as text with a CHECK;
-- row-level security, forced, at the end (INV-01).

-- ---- Who the shop buys from ------------------------------------------------------------------

create table supplier (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null references tenant (id),
    name         text not null,
    phone        text,
    -- Needed to claim input VAT.
    vat_no       text,
    -- Payment terms in days; 0 is cash on delivery.
    terms_days   int not null default 0 check (terms_days between 0 and 365),
    archived_at  timestamptz,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    unique (tenant_id, id),
    unique (tenant_id, name)
);

-- ---- Where stock is kept ---------------------------------------------------------------------

create table stock_location (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null,
    branch_id    uuid not null,
    -- Shop floor, store room ...
    name         text not null,
    archived_at  timestamptz,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    unique (tenant_id, id),
    unique (tenant_id, branch_id, name),
    foreign key (tenant_id, branch_id) references branch (tenant_id, id)
);

-- One lot of an SKU at one location, with its expiry and cost: the level stock is really kept at.
-- A chosen or scanned batch wins, otherwise the earliest expiry is used (FEFO, BR-04, INV-14);
-- expired and blocked batches are never sold (BR-09).
create table batch (
    id             uuid primary key default uuidv7(),
    tenant_id      uuid not null,
    sku_id         uuid not null,
    location_id    uuid not null,
    -- Lot number and expiry; both empty for an SKU that isn't batch-tracked.
    batch_no       text,
    expiry_date    date,
    -- Cost per base unit.
    unit_cost      numeric(19,4) not null check (unit_cost >= 0),
    -- The batch's own price when it differs; empty uses the price list.
    selling_price  numeric(19,4) check (selling_price >= 0),
    status         text not null default 'OPEN' check (status in ('OPEN', 'BLOCKED', 'DEPLETED')),
    created_at     timestamptz not null default now(),
    created_by     uuid,
    updated_at     timestamptz,
    updated_by     uuid,
    version        bigint not null default 0,
    unique (tenant_id, id),
    -- One batch per lot and expiry at a location; a delivery of the same lot tops it up.
    unique nulls not distinct (tenant_id, location_id, sku_id, batch_no, expiry_date),
    foreign key (tenant_id, sku_id) references sku (tenant_id, id),
    foreign key (tenant_id, location_id) references stock_location (tenant_id, id)
);
-- FEFO: the sellable batches of an SKU, earliest expiry first.
create index batch_fefo on batch (tenant_id, sku_id, location_id, expiry_date) where status = 'OPEN';

-- ---- Deliveries (GRN) ------------------------------------------------------------------------

-- A draft until posted; posting adds the stock, one movement per line (INV-04), and a posted
-- receipt is never edited.
create table goods_receipt (
    id                   uuid primary key default uuidv7(),
    tenant_id            uuid not null,
    supplier_id          uuid not null,
    branch_id            uuid not null,
    supplier_invoice_no  text,
    status               text not null default 'DRAFT' check (status in ('DRAFT', 'POSTED')),
    posted_at            timestamptz,
    posted_by            uuid,
    created_at           timestamptz not null default now(),
    created_by           uuid,
    updated_at           timestamptz,
    updated_by           uuid,
    version              bigint not null default 0,
    unique (tenant_id, id),
    foreign key (tenant_id, supplier_id) references supplier (tenant_id, id),
    foreign key (tenant_id, branch_id) references branch (tenant_id, id),
    foreign key (tenant_id, posted_by) references app_user (tenant_id, id),
    -- The supplier's invoice number is needed before posting.
    check (status = 'DRAFT' or (supplier_invoice_no is not null and posted_at is not null))
);
-- The same supplier invoice can't be posted twice: that would add the stock twice.
create unique index goods_receipt_invoice_posted_once
    on goods_receipt (tenant_id, supplier_id, supplier_invoice_no) where status = 'POSTED';

create table goods_receipt_line (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null,
    receipt_id   uuid not null,
    sku_id       uuid not null,
    -- From the pack or the GS1 code: AIs (01), (10) and (17) fill the SKU, batch and expiry.
    batch_no     text,
    expiry_date  date,
    -- In the unit chosen, pack or base; posting converts it to the base unit.
    qty          numeric(14,3) not null check (qty > 0),
    unit_id      uuid not null,
    unit_cost    numeric(19,4) not null check (unit_cost >= 0),
    -- The batch created or topped up when the receipt is posted.
    batch_id     uuid,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    foreign key (tenant_id, receipt_id) references goods_receipt (tenant_id, id) on delete cascade,
    foreign key (tenant_id, sku_id) references sku (tenant_id, id),
    foreign key (tenant_id, unit_id) references unit (tenant_id, id),
    foreign key (tenant_id, batch_id) references batch (tenant_id, id)
);
create index goods_receipt_line_by_receipt on goods_receipt_line (tenant_id, receipt_id);

-- ---- The stock ledger (INV-04) ---------------------------------------------------------------

-- Every change to stock is one row here: a signed quantity in base units and the document that
-- caused it. Never updated or deleted; a mistake is corrected by another movement.
create table stock_movement (
    id           uuid primary key default uuidv7(),
    -- Order of movements, for the nightly rebuild of the balances and for reports.
    seq          bigint generated always as identity unique,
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
    occurred_at  timestamptz not null,
    created_at   timestamptz not null default now(),
    created_by   uuid not null,
    unique (tenant_id, id),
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
);
create index stock_movement_by_batch on stock_movement (tenant_id, batch_id, seq);
create index stock_movement_by_ref on stock_movement (tenant_id, ref_type, ref_id);

-- Append-only: the application adds movements and reads them, never changes or removes one
-- (INV-04, DB-02).
revoke update, delete, truncate on stock_movement from retailos_app;

-- How much of each batch is on hand now: a projection of the ledger, rebuilt from it nightly to
-- catch drift. It can go below zero, because short stock never blocks an offline sale (BR-05).
create table stock_balance (
    tenant_id    uuid not null,
    batch_id     uuid not null,
    -- Copied for fast lookups.
    sku_id       uuid not null,
    location_id  uuid not null,
    on_hand      numeric(14,3) not null default 0,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    primary key (tenant_id, batch_id),
    foreign key (tenant_id, batch_id) references batch (tenant_id, id),
    foreign key (tenant_id, sku_id) references sku (tenant_id, id),
    foreign key (tenant_id, location_id) references stock_location (tenant_id, id)
);
create index stock_balance_by_sku on stock_balance (tenant_id, sku_id, location_id);

-- A problem found when a sale reached the server, for a manager to resolve. Resolving never edits
-- the sale (INV-02).
create table stock_exception (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null,
    -- The movement that raised it.
    movement_id  uuid,
    -- The sale involved. No foreign key: sale is partitioned by business date (V4).
    sale_id      uuid,
    type         text not null check (type in (
                     'NEGATIVE_STOCK', 'PRICE_MISMATCH', 'EXPIRED_BATCH_SOLD', 'CLOCK_SKEW')),
    status       text not null default 'OPEN' check (status in ('OPEN', 'RESOLVED')),
    -- The action taken and the manager's note.
    resolution   text,
    resolved_at  timestamptz,
    resolved_by  uuid,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    foreign key (tenant_id, movement_id) references stock_movement (tenant_id, id),
    foreign key (tenant_id, resolved_by) references app_user (tenant_id, id),
    check (status = 'OPEN'
           or (resolution is not null and resolved_at is not null and resolved_by is not null))
);
-- The manager's to-do list.
create index stock_exception_open on stock_exception (tenant_id, created_at) where status = 'OPEN';

-- ---- Stock counts ----------------------------------------------------------------------------

-- A full count, one category, or a short cycle count. Posting makes one COUNT_CORRECTION
-- movement per product that differs; lines not counted keep their stock.
create table stock_count (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null,
    location_id  uuid not null,
    type         text not null check (type in ('FULL', 'CATEGORY', 'CYCLE')),
    -- Set for a CATEGORY count.
    category_id  uuid,
    -- Expected quantities hidden while counting.
    blind        boolean not null default true,
    status       text not null default 'COUNTING' check (status in ('COUNTING', 'REVIEW', 'POSTED')),
    posted_at    timestamptz,
    posted_by    uuid,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    unique (tenant_id, id),
    foreign key (tenant_id, location_id) references stock_location (tenant_id, id),
    foreign key (tenant_id, category_id) references category (tenant_id, id),
    foreign key (tenant_id, posted_by) references app_user (tenant_id, id),
    check (type <> 'CATEGORY' or category_id is not null)
);

create table stock_count_line (
    tenant_id   uuid not null,
    count_id    uuid not null,
    sku_id      uuid not null,
    -- A snapshot when the count started, in base units.
    expected    numeric(14,3) not null,
    -- Empty until counted.
    counted     numeric(14,3) check (counted >= 0),
    created_at  timestamptz not null default now(),
    created_by  uuid,
    updated_at  timestamptz,
    updated_by  uuid,
    version     bigint not null default 0,
    primary key (tenant_id, count_id, sku_id),
    foreign key (tenant_id, count_id) references stock_count (tenant_id, id) on delete cascade,
    foreign key (tenant_id, sku_id) references sku (tenant_id, id)
);

-- ---- Row-level security on every table (INV-01), as in V1 ------------------------------------

do $$
declare
    t text;
begin
    foreach t in array array[
        'supplier', 'stock_location', 'batch', 'goods_receipt', 'goods_receipt_line',
        'stock_movement', 'stock_balance', 'stock_exception', 'stock_count', 'stock_count_line']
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
