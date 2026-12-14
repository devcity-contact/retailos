-- Step 4 of the database build order: sales (DB-07, ../Doc/data-model.html#db-build-order,
-- ../Doc/data-dictionary.html). What happened at the till: sales and their lines, the batches
-- they used, payments, returns and refunds, held bills, customers and their credit, and tax
-- documents. Created last because it points to every other area.
--
-- The same rules as V1 to V3: tenant_id everywhere, child rows pointing to (tenant_id, id) of
-- their parent, the DB-03 conventions, and forced row-level security at the end (INV-01).
--
-- A sale is a fact (INV-02): never rejected, updated or deleted; a correction is a return or a
-- credit note. Its id, and the ids of the facts that come with it, are made on the register and
-- are the idempotency key (INV-05). Price, discount, tax rate and batch cost are copied onto the
-- line when it is sold, so later changes never alter it (INV-10).
--
-- Partitioning (data-model.html#partitioning): sale, sale_line and payment are split by month on
-- business_date, because partitioning a filled table later is slow. A primary or unique key on
-- them must include business_date, so a row that points to a sale or a line carries the sale's
-- business_date too, and receipt numbers are kept unique in receipt_registry instead.

-- ---- Monthly partitions ----------------------------------------------------------------------

-- Creates the partition of a table for the month containing the given day, if it doesn't exist.
-- The application and reporting roles get no rights on a partition: they reach the rows through
-- the parent, where the privileges and the row-level security policy apply. A partition has no
-- policy of its own, so direct access would bypass them. DB-10 schedules this a few months ahead.
create function create_month_partition(parent regclass, day date) returns void
    language plpgsql
as $$
declare
    first_day date := date_trunc('month', day)::date;
    name      text := format('%s_y%sm%s', parent, to_char(first_day, 'YYYY'), to_char(first_day, 'MM'));
begin
    execute format('create table if not exists %I partition of %s for values from (%L) to (%L)',
                   name, parent, first_day, (first_day + interval '1 month')::date);
    execute format('revoke all on %I from retailos_app, retailos_reporting', name);
end
$$;
revoke execute on function create_month_partition(regclass, date) from public;

-- ---- Who buys --------------------------------------------------------------------------------

-- A known customer; most sales are to walk-in customers and have none. PDPA: keep only what is
-- needed, and record when and where marketing consent was given.
create table customer (
    id              uuid primary key default uuidv7(),
    tenant_id       uuid not null references tenant (id),
    name            text not null,
    -- Used to find them at the till; masked in lists.
    phone           text,
    -- For tax invoices.
    vat_no          text,
    consent_sms     boolean not null default false,
    consent_email   boolean not null default false,
    consent_at      timestamptz,
    consent_source  text,
    archived_at     timestamptz,
    created_at      timestamptz not null default now(),
    created_by      uuid,
    updated_at      timestamptz,
    updated_by      uuid,
    version         bigint not null default 0,
    unique (tenant_id, id),
    check (not (consent_sms or consent_email) or (consent_at is not null and consent_source is not null))
);
create index customer_by_phone on customer (tenant_id, phone) where phone is not null;

-- Buy now, pay later, up to a limit; over it needs a manager (BR-07).
create table credit_account (
    id            uuid primary key default uuidv7(),
    tenant_id     uuid not null,
    customer_id   uuid not null,
    credit_limit  numeric(19,4) not null check (credit_limit >= 0),
    terms_days    int not null default 30 check (terms_days between 0 and 365),
    archived_at   timestamptz,
    created_at    timestamptz not null default now(),
    created_by    uuid,
    updated_at    timestamptz,
    updated_by    uuid,
    version       bigint not null default 0,
    unique (tenant_id, id),
    unique (tenant_id, customer_id),
    foreign key (tenant_id, customer_id) references customer (tenant_id, id)
);

-- ---- How customers pay -----------------------------------------------------------------------

-- Cash, card, LankaQR, credit ...; each shop's own list.
create table tender_type (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null references tenant (id),
    code         text not null check (code ~ '^[A-Z][A-Z0-9_]*$'),
    name         text not null,
    archived_at  timestamptz,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    unique (tenant_id, id),
    unique (tenant_id, code)
);

-- ---- The sale (partitioned) ------------------------------------------------------------------

create table sale (
    -- Made on the register (INV-05).
    id                uuid not null default uuidv7(),
    tenant_id         uuid not null,
    branch_id         uuid not null,
    register_id       uuid not null,
    cash_session_id   uuid not null,
    -- Empty for a walk-in customer.
    customer_id       uuid,
    -- {branch}-{register}-{seq}, gap-free per register (INV-06), e.g. CMB01-R02-000154.
    receipt_no        text not null check (receipt_no ~ '^[A-Z0-9]{2,12}-[A-Z0-9]{2,12}-[0-9]{6,}$'),
    receipt_seq       bigint not null check (receipt_seq > 0),
    status            text not null check (status in ('OPEN', 'COMPLETED', 'VOIDED')),
    price_list_id     uuid not null,
    subtotal          numeric(19,4) not null,
    discount_total    numeric(19,4) not null default 0 check (discount_total >= 0),
    tax_total         numeric(19,4) not null check (tax_total >= 0),
    rounding          numeric(19,4) not null default 0,
    grand_total       numeric(19,4) not null check (grand_total >= 0),
    currency          char(3) not null default 'LKR' check (currency ~ '^[A-Z]{3}$'),
    -- The register's clock; created_at is the server's.
    completed_at      timestamptz,
    -- The day the sale counts for, from its shift and the branch's time zone (INV-15).
    business_date     date not null,
    cashier_id        uuid not null,
    register_app_ver  text not null,
    attributes        jsonb not null default '{}',
    created_at        timestamptz not null default now(),
    created_by        uuid,
    primary key (id, business_date),
    unique (tenant_id, id, business_date),
    foreign key (tenant_id, branch_id) references branch (tenant_id, id),
    foreign key (tenant_id, register_id) references register (tenant_id, id),
    foreign key (tenant_id, cash_session_id) references cash_session (tenant_id, id),
    foreign key (tenant_id, customer_id) references customer (tenant_id, id),
    foreign key (tenant_id, price_list_id) references price_list (tenant_id, id),
    foreign key (tenant_id, cashier_id) references app_user (tenant_id, id),
    check (status <> 'COMPLETED' or completed_at is not null)
) partition by range (business_date);
create index sale_by_branch_day on sale (tenant_id, branch_id, business_date);
create index sale_by_receipt_no on sale (tenant_id, receipt_no);
create index sale_by_customer on sale (tenant_id, customer_id) where customer_id is not null;

-- Receipt numbers must be unique across partitions, which a key on sale can't promise, so each
-- one is also written here in the same transaction (INV-06).
create table receipt_registry (
    tenant_id      uuid not null,
    register_id    uuid not null,
    receipt_seq    bigint not null check (receipt_seq > 0),
    sale_id        uuid not null,
    -- Finds the sale's partition.
    business_date  date not null,
    created_at     timestamptz not null default now(),
    created_by     uuid,
    primary key (tenant_id, register_id, receipt_seq),
    unique (tenant_id, sale_id),
    foreign key (tenant_id, register_id) references register (tenant_id, id),
    foreign key (tenant_id, sale_id, business_date) references sale (tenant_id, id, business_date)
);

create table sale_line (
    id             uuid not null default uuidv7(),
    tenant_id      uuid not null,
    sale_id        uuid not null,
    line_no        int not null check (line_no > 0),
    sku_id         uuid not null,
    -- In the unit sold, and converted to the base unit.
    qty            numeric(14,3) not null check (qty > 0),
    unit_id        uuid not null,
    base_qty       numeric(14,3) not null check (base_qty > 0),
    -- Snapshots (INV-10): later price or tax changes never alter the line (BR-02).
    unit_price     numeric(19,4) not null check (unit_price >= 0),
    discount       numeric(19,4) not null default 0 check (discount >= 0),
    tax_rate_id    uuid not null,
    tax_rate       numeric(7,4) not null check (tax_rate >= 0 and tax_rate <= 100),
    tax_amount     numeric(19,4) not null check (tax_amount >= 0),
    line_total     numeric(19,4) not null check (line_total >= 0),
    -- Who performed it, for services and commission.
    staff_id       uuid,
    -- The batch the cashier chose or a GS1 code named (INV-14).
    batch_hint     uuid,
    business_date  date not null,
    created_at     timestamptz not null default now(),
    created_by     uuid,
    primary key (id, business_date),
    unique (tenant_id, id, business_date),
    unique (tenant_id, sale_id, business_date, line_no),
    foreign key (tenant_id, sale_id, business_date) references sale (tenant_id, id, business_date),
    foreign key (tenant_id, sku_id) references sku (tenant_id, id),
    foreign key (tenant_id, unit_id) references unit (tenant_id, id),
    foreign key (tenant_id, tax_rate_id) references tax_rate (tenant_id, id),
    foreign key (tenant_id, staff_id) references app_user (tenant_id, id),
    foreign key (tenant_id, batch_hint) references batch (tenant_id, id)
) partition by range (business_date);
create index sale_line_by_sku on sale_line (tenant_id, sku_id, business_date);

-- Which batches a line took its stock from, at what cost; one line can use several (INV-14).
create table sale_line_allocation (
    tenant_id      uuid not null,
    sale_line_id   uuid not null,
    -- The line's business_date, to find its partition.
    business_date  date not null,
    batch_id       uuid not null,
    -- Base units from this batch.
    qty            numeric(14,3) not null check (qty > 0),
    -- Snapshot, so profit is right (INV-10).
    unit_cost      numeric(19,4) not null check (unit_cost >= 0),
    created_at     timestamptz not null default now(),
    created_by     uuid,
    primary key (tenant_id, sale_line_id, batch_id),
    foreign key (tenant_id, sale_line_id, business_date)
        references sale_line (tenant_id, id, business_date),
    foreign key (tenant_id, batch_id) references batch (tenant_id, id)
);
create index sale_line_allocation_by_batch on sale_line_allocation (tenant_id, batch_id);

-- How a sale was paid; a split payment is several rows. Never card data (INV-11).
create table payment (
    id             uuid not null default uuidv7(),
    tenant_id      uuid not null,
    sale_id        uuid not null,
    business_date  date not null,
    tender_id      uuid not null,
    amount         numeric(19,4) not null check (amount > 0),
    -- A slip number or the last four digits: anything that looks like a card number is refused.
    reference      text check (length(reference) <= 40 and reference !~ '[0-9]{12,}'),
    created_at     timestamptz not null default now(),
    created_by     uuid,
    primary key (id, business_date),
    foreign key (tenant_id, sale_id, business_date) references sale (tenant_id, id, business_date),
    foreign key (tenant_id, tender_id) references tender_type (tenant_id, id)
) partition by range (business_date);
create index payment_by_sale on payment (tenant_id, sale_id, business_date);

-- ---- Returns and refunds ---------------------------------------------------------------------

-- A return against an earlier sale; stock goes back to its original batch. Never more than was
-- bought minus earlier returns (BR-06, checked by the Sales module).
create table sale_return (
    -- Made on the register (INV-05).
    id                  uuid primary key default uuidv7(),
    tenant_id           uuid not null,
    sale_id             uuid not null,
    sale_business_date  date not null,
    register_id         uuid not null,
    cash_session_id     uuid not null,
    cashier_id          uuid not null,
    reason              text not null check (length(trim(reason)) > 0),
    -- A manager, when needed: refunds above the limit.
    approved_by         uuid,
    refund_total        numeric(19,4) not null check (refund_total >= 0),
    returned_at         timestamptz not null,
    -- The day the return counts for.
    business_date       date not null,
    created_at          timestamptz not null default now(),
    created_by          uuid,
    unique (tenant_id, id),
    foreign key (tenant_id, sale_id, sale_business_date) references sale (tenant_id, id, business_date),
    foreign key (tenant_id, register_id) references register (tenant_id, id),
    foreign key (tenant_id, cash_session_id) references cash_session (tenant_id, id),
    foreign key (tenant_id, cashier_id) references app_user (tenant_id, id),
    foreign key (tenant_id, approved_by) references app_user (tenant_id, id)
);
create index sale_return_by_sale on sale_return (tenant_id, sale_id);

create table sale_return_line (
    tenant_id           uuid not null,
    return_id           uuid not null,
    sale_line_id        uuid not null,
    sale_business_date  date not null,
    qty                 numeric(14,3) not null check (qty > 0),
    amount              numeric(19,4) not null check (amount >= 0),
    created_at          timestamptz not null default now(),
    created_by          uuid,
    primary key (tenant_id, return_id, sale_line_id),
    foreign key (tenant_id, return_id) references sale_return (tenant_id, id),
    foreign key (tenant_id, sale_line_id, sale_business_date)
        references sale_line (tenant_id, id, business_date)
);

-- How a refund was paid back, normally the original way.
create table refund_payment (
    id          uuid primary key default uuidv7(),
    tenant_id   uuid not null,
    return_id   uuid not null,
    tender_id   uuid not null,
    amount      numeric(19,4) not null check (amount > 0),
    created_at  timestamptz not null default now(),
    created_by  uuid,
    foreign key (tenant_id, return_id) references sale_return (tenant_id, id),
    foreign key (tenant_id, tender_id) references tender_type (tenant_id, id)
);

-- ---- Held bills ------------------------------------------------------------------------------

-- A cart put on hold to serve someone else. Not a sale: nothing moves stock until it completes.
create table held_bill (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null,
    -- Held bills stay on the register that held them.
    register_id  uuid not null,
    held_by      uuid not null,
    -- The lines and the customer.
    cart         jsonb not null,
    held_at      timestamptz not null,
    status       text not null default 'HELD' check (status in ('HELD', 'RESUMED', 'DISCARDED')),
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    foreign key (tenant_id, register_id) references register (tenant_id, id),
    foreign key (tenant_id, held_by) references app_user (tenant_id, id)
);
create index held_bill_on_register on held_bill (tenant_id, register_id) where status = 'HELD';

-- ---- Credit --------------------------------------------------------------------------------

-- Every charge and payment on a credit account; the balance is the sum. Never edited: a mistake
-- is fixed with a new entry.
create table credit_ledger (
    id                  uuid primary key default uuidv7(),
    tenant_id           uuid not null,
    account_id          uuid not null,
    -- Set for a credit sale.
    sale_id             uuid,
    sale_business_date  date,
    -- The sale number or payment reference.
    ref                 text not null,
    -- Positive for a sale, negative for a payment.
    amount              numeric(19,4) not null check (amount <> 0),
    occurred_at         timestamptz not null,
    created_at          timestamptz not null default now(),
    created_by          uuid,
    foreign key (tenant_id, account_id) references credit_account (tenant_id, id),
    foreign key (tenant_id, sale_id, sale_business_date) references sale (tenant_id, id, business_date),
    -- Both or neither, or the foreign key above would be skipped.
    check ((sale_id is null) = (sale_business_date is null))
);
create index credit_ledger_by_account on credit_ledger (tenant_id, account_id, occurred_at);

-- ---- Tax documents ---------------------------------------------------------------------------

-- A tax invoice, credit note or debit note, with its own gap-free number series per register.
-- Never changed after issue except for its e-invoicing status; corrections are new notes. Only
-- the Tax module works out tax (INV-07).
create table tax_document (
    id                  uuid primary key default uuidv7(),
    tenant_id           uuid not null,
    register_id         uuid not null,
    type                text not null check (type in ('TAX_INVOICE', 'CREDIT_NOTE', 'DEBIT_NOTE')),
    -- e.g. CMB01-R02-TI-000031.
    number              text not null,
    number_seq          bigint not null check (number_seq > 0),
    -- The sale, for an invoice; the return, for a credit note from a return.
    sale_id             uuid,
    sale_business_date  date,
    return_id           uuid,
    buyer_vat_no        text,
    issued_at           timestamptz not null,
    -- NA until RAMIS e-invoicing arrives (R3).
    fiscal_status       text not null default 'NA'
                        check (fiscal_status in ('NA', 'PENDING', 'SENT', 'FAILED')),
    created_at          timestamptz not null default now(),
    created_by          uuid,
    updated_at          timestamptz,
    updated_by          uuid,
    version             bigint not null default 0,
    unique (tenant_id, id),
    unique (tenant_id, number),
    unique (tenant_id, register_id, type, number_seq),
    foreign key (tenant_id, register_id) references register (tenant_id, id),
    foreign key (tenant_id, sale_id, sale_business_date) references sale (tenant_id, id, business_date),
    foreign key (tenant_id, return_id) references sale_return (tenant_id, id),
    check ((sale_id is null) = (sale_business_date is null)),
    check (type <> 'TAX_INVOICE' or sale_id is not null)
);

-- Each attempt to send a tax document to the IRD; does nothing until RAMIS arrives (R3).
create table fiscal_submission (
    id           uuid primary key default uuidv7(),
    tenant_id    uuid not null,
    document_id  uuid not null,
    status       text not null default 'PENDING' check (status in ('PENDING', 'ACCEPTED', 'REJECTED')),
    attempts     int not null default 0 check (attempts >= 0),
    last_error   text,
    created_at   timestamptz not null default now(),
    created_by   uuid,
    updated_at   timestamptz,
    updated_by   uuid,
    version      bigint not null default 0,
    foreign key (tenant_id, document_id) references tax_document (tenant_id, id)
);

-- ---- Facts are append-only (INV-02, INV-06, DB-02) -------------------------------------------

revoke update, delete, truncate on
    sale, sale_line, sale_line_allocation, payment, receipt_registry,
    sale_return, sale_return_line, refund_payment, credit_ledger
    from retailos_app;

-- ---- Partitions: a default for any day, and the months around now ----------------------------
-- A synced sale is never rejected (INV-02), so a business date outside the monthly partitions,
-- such as a register that was offline for long or has a wrong clock, lands in the default
-- partition instead of failing. DB-10 adds the job that keeps months ahead and moves rows out
-- of the default.

do $$
declare
    t     text;
    month date;
begin
    foreach t in array array['sale', 'sale_line', 'payment']
    loop
        execute format('create table %I partition of %I default', t || '_default', t);
        execute format('revoke all on %I from retailos_app, retailos_reporting', t || '_default');
        for month in
            select generate_series(date_trunc('month', current_date) - interval '1 month',
                                   date_trunc('month', current_date) + interval '3 months',
                                   interval '1 month')::date
        loop
            perform create_month_partition(t::regclass, month);
        end loop;
    end loop;
end
$$;

-- ---- Row-level security on every table (INV-01), as in V1 ------------------------------------
-- On a partitioned table the policy applies to every query through it.

do $$
declare
    t text;
begin
    foreach t in array array[
        'customer', 'credit_account', 'tender_type', 'sale', 'receipt_registry', 'sale_line',
        'sale_line_allocation', 'payment', 'sale_return', 'sale_return_line', 'refund_payment',
        'held_bill', 'credit_ledger', 'tax_document', 'fiscal_submission']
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
