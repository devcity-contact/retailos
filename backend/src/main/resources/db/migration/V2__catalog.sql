-- Step 2 of the database build order: the catalog (DB-05, ../Doc/data-model.html#db-build-order,
-- ../Doc/data-dictionary.html). What the shop sells and at what price: products and their
-- variants (SKUs), barcodes, units and pack conversions, categories, brands, tax rates, price
-- lists and discount limits. Points back to step 1 (tenant, branch, role).
--
-- The same rules as V1__store_and_staff.sql: tenant_id on every table and child rows pointing to
-- (tenant_id, id) of their parent; uuidv7() ids; money numeric(19,4), quantities numeric(14,3);
-- created_* everywhere, updated_*/version on rows that change, archived_at on master data;
-- enums as text with a CHECK; row-level security, forced, at the end (INV-01).

-- ---- How products are grouped ---------------------------------------------------------------

create table brand (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null references tenant (id),
    name         text not null,
    archived_at  timestamptz,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    unique (tenant_id, id),
    unique (tenant_id, name)
);

create table category (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null references tenant (id),
    -- Empty for a top-level category.
    parent_id    uuid,
    name         text not null,
    -- Order and colour of the category buttons on the register.
    sort_order   int not null default 0,
    colour       text check (colour ~ '^#[0-9A-Fa-f]{6}$'),
    archived_at  timestamptz,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    unique (tenant_id, id),
    unique nulls not distinct (tenant_id, parent_id, name),
    foreign key (tenant_id, parent_id) references category (tenant_id, id),
    check (parent_id is distinct from id)
);

-- ---- Tax rates (BR-11: rules with dates, never hard-coded) -----------------------------------

create table tax_rate (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null references tenant (id),
    -- VAT standard, VAT exempt ...
    name         text not null,
    -- A percentage: 18.0000 or 0.
    rate         numeric(7,4) not null check (rate >= 0 and rate <= 100),
    valid_from   date not null,
    -- Empty while current. A past rate is never edited: sale lines keep the rate they used (INV-10).
    valid_to     date,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    unique (tenant_id, id),
    unique (tenant_id, name, valid_from),
    check (valid_to is null or valid_to >= valid_from)
);

-- ---- Units of measure ----------------------------------------------------------------------

create table unit (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null references tenant (id),
    -- Piece, Strip, Kilogram, Box ...
    name         text not null,
    symbol       text not null,
    -- 0 for counted units, 3 for weights (kg to the gram); a unit in use never switches.
    decimals     int not null default 0 check (decimals between 0 and 3),
    archived_at  timestamptz,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    unique (tenant_id, id),
    unique (tenant_id, name)
);

-- ---- What the shop sells ------------------------------------------------------------------

create table product (
    id             uuid primary key default uuidv7(),
    tenant_id      uuid not null,
    category_id    uuid not null,
    -- Empty for none.
    brand_id       uuid,
    -- The name in English, Sinhala and Tamil; the register shows the shop's language.
    name           text not null,
    name_si        text,
    name_ta        text,
    -- Stock is kept per batch with an expiry date (pharmacy, grocery).
    batch_tracked  boolean not null default false,
    -- Its tax class; the tax module works out the tax (INV-07).
    tax_rate_id    uuid not null,
    -- Display-only extras; never logic.
    attributes     jsonb not null default '{}',
    -- Archived, never deleted, once it has been sold.
    archived_at    timestamptz,
    created_at     timestamptz not null default now(),
    created_by     uuid,
    updated_at     timestamptz,
    updated_by     uuid,
    version        bigint not null default 0,
    unique (tenant_id, id),
    foreign key (tenant_id, category_id) references category (tenant_id, id),
    foreign key (tenant_id, brand_id) references brand (tenant_id, id),
    foreign key (tenant_id, tax_rate_id) references tax_rate (tenant_id, id)
);
create index product_by_category on product (tenant_id, category_id);

-- A sellable variant: size, strength, colour. Stock, prices and barcodes hang off the SKU.
create table sku (
    id             uuid primary key default uuidv7(),
    tenant_id      uuid not null,
    product_id     uuid not null,
    -- The shop's own code, e.g. MP-400.
    sku_code       text not null,
    -- 400 g, 500 ml, Red ...
    variant_label  text,
    -- The unit stock is counted in; stock is always kept in it.
    base_unit_id   uuid not null,
    -- Low-stock alert level, in the base unit.
    reorder_level  numeric(14,3) check (reorder_level >= 0),
    archived_at    timestamptz,
    created_at     timestamptz not null default now(),
    created_by     uuid,
    updated_at     timestamptz,
    updated_by     uuid,
    version        bigint not null default 0,
    unique (tenant_id, id),
    unique (tenant_id, sku_code),
    foreign key (tenant_id, product_id) references product (tenant_id, id),
    foreign key (tenant_id, base_unit_id) references unit (tenant_id, id)
);
create index sku_by_product on sku (tenant_id, product_id);

-- How many base units are in one pack of an SKU, e.g. 1 box = 10 strips.
create table unit_conversion (
    tenant_id   uuid not null,
    sku_id      uuid not null,
    -- The pack unit.
    unit_id     uuid not null,
    -- Base units in one pack.
    factor      numeric(14,3) not null check (factor > 0),
    created_at  timestamptz not null default now(),
    created_by  uuid,
    updated_at  timestamptz,
    updated_by  uuid,
    version     bigint not null default 0,
    primary key (tenant_id, sku_id, unit_id),
    foreign key (tenant_id, sku_id) references sku (tenant_id, id),
    foreign key (tenant_id, unit_id) references unit (tenant_id, id)
);

-- A code that finds an SKU when it is scanned.
create table barcode (
    id          uuid primary key default uuidv7(),
    tenant_id   uuid not null,
    sku_id      uuid not null,
    code        text not null check (length(code) between 1 and 64),
    type        text not null check (type in ('EAN13', 'GS1_DM', 'PLU', 'INTERNAL')),
    -- Set when the barcode is on a pack, e.g. a box of 10 strips.
    unit_id     uuid,
    created_at  timestamptz not null default now(),
    created_by  uuid,
    updated_at  timestamptz,
    updated_by  uuid,
    version     bigint not null default 0,
    -- One code finds one SKU in a shop; the import checks this too.
    unique (tenant_id, code),
    foreign key (tenant_id, sku_id) references sku (tenant_id, id),
    foreign key (tenant_id, unit_id) references unit (tenant_id, id)
);
create index barcode_by_sku on barcode (tenant_id, sku_id);

-- ---- Prices --------------------------------------------------------------------------------

-- Retail (the default), Wholesale, or one branch's own prices. A sale uses the customer's list,
-- then the branch's, then Retail.
create table price_list (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null references tenant (id),
    name         text not null,
    -- Empty means every branch.
    branch_id    uuid,
    archived_at  timestamptz,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    unique (tenant_id, id),
    unique (tenant_id, name),
    foreign key (tenant_id, branch_id) references branch (tenant_id, id)
);

-- The price of one SKU in one unit on one list, from a moment on. A change is a new row: past
-- sales keep the price they used (INV-10), and registers switch at valid_from, offline too.
create table price_list_item (
    tenant_id      uuid not null,
    price_list_id  uuid not null,
    sku_id         uuid not null,
    unit_id        uuid not null,
    -- Selling price including VAT.
    price          numeric(19,4) not null check (price >= 0),
    valid_from     timestamptz not null,
    created_at     timestamptz not null default now(),
    created_by     uuid,
    primary key (tenant_id, price_list_id, sku_id, unit_id, valid_from),
    foreign key (tenant_id, price_list_id) references price_list (tenant_id, id),
    foreign key (tenant_id, sku_id) references sku (tenant_id, id),
    foreign key (tenant_id, unit_id) references unit (tenant_id, id)
);
create index price_list_item_by_sku on price_list_item (tenant_id, sku_id);

-- ---- Discount limits (BR-01) ----------------------------------------------------------------

-- How much a role may discount at the till; above it a manager overrides, recorded with who and
-- why.
create table discount_rule (
    id          uuid primary key default uuidv7(),
    tenant_id   uuid not null,
    role_id     uuid not null,
    -- The largest percent and the largest amount per line.
    max_pct     numeric(5,2) not null check (max_pct between 0 and 100),
    max_amount  numeric(19,4) check (max_amount >= 0),
    -- Above the limit: PIN (a manager approves) or NO (not allowed).
    above       text not null default 'PIN' check (above in ('PIN', 'NO')),
    created_at  timestamptz not null default now(),
    created_by  uuid,
    updated_at  timestamptz,
    updated_by  uuid,
    version     bigint not null default 0,
    unique (tenant_id, role_id),
    foreign key (tenant_id, role_id) references role (tenant_id, id)
);

-- ---- Row-level security on every table (INV-01), as in V1 ------------------------------------

do $$
declare
    t text;
begin
    foreach t in array array[
        'brand', 'category', 'tax_rate', 'unit', 'product', 'sku', 'unit_conversion', 'barcode',
        'price_list', 'price_list_item', 'discount_rule']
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
