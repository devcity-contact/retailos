-- Receipt settings and the business logo (BIZ-03, ../Doc/data-dictionary.html). Expand-only
-- (INV-13): two new tables, one row per shop each, with row-level security (INV-01).

-- How the shop's receipts look (A-84). Made the first time an owner saves; until then the defaults
-- here apply. Text lines are at most 42 characters, a line of 80 mm paper.
create table receipt_settings (
    id                   uuid primary key default uuidv7(),
    tenant_id            uuid not null unique references tenant (id),
    header_line1         text check (char_length(header_line1) <= 42),
    header_line2         text check (char_length(header_line2) <= 42),
    phone                text check (char_length(phone) <= 42),
    return_policy        text check (char_length(return_policy) <= 42),
    footer               text check (char_length(footer) <= 42),
    print_logo           boolean not null default true,
    print_cashier        boolean not null default true,
    print_vat_breakdown  boolean not null default true,
    print_barcode        boolean not null default true,
    print_qr             boolean not null default false,
    languages            text not null default 'EN' check (languages in ('EN', 'EN_SI', 'EN_TA', 'ALL')),
    paper_width          int not null default 80 check (paper_width in (58, 80)),
    tax_invoice_paper    text not null default 'A4' check (tax_invoice_paper in ('A4', '80')),
    created_at           timestamptz not null default now(),
    created_by           uuid,
    updated_at           timestamptz,
    updated_by           uuid,
    version              bigint not null default 0
);

-- The business's logo, printed on receipts and shown in the admin app: small and per shop, so it is
-- kept here and backed up with everything else. PNG or JPEG only, checked by its first bytes.
create table tenant_logo (
    id            uuid primary key default uuidv7(),
    tenant_id     uuid not null unique references tenant (id),
    content_type  text not null check (content_type in ('image/png', 'image/jpeg')),
    content       bytea not null,
    size_bytes    int not null check (size_bytes > 0 and size_bytes <= 512000),
    -- SHA-256 of the content, hex: the ETag and the logo URL's version.
    sha256        text not null check (sha256 ~ '^[0-9a-f]{64}$'),
    created_at    timestamptz not null default now(),
    created_by    uuid,
    updated_at    timestamptz,
    updated_by    uuid,
    version       bigint not null default 0,
    check (octet_length(content) = size_bytes)
);

-- Each transaction sets app.tenant_id (TNT-02); a shop sees only its own rows (INV-01).
alter table receipt_settings enable row level security;
alter table receipt_settings force row level security;
create policy tenant_isolation on receipt_settings
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

alter table tenant_logo enable row level security;
alter table tenant_logo force row level security;
create policy tenant_isolation on tenant_logo
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Reports have no use for the logo's bytes.
revoke all on tenant_logo from retailos_reporting;
