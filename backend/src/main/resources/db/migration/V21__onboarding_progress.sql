-- Onboarding progress (BIZ-04, ../Doc/data-dictionary.html): one row per wizard step the owner
-- finished or skipped; a step without a row is still to do. Each step's data is saved through its own
-- endpoint. Expand-only (INV-13).
create table onboarding_step (
    id          uuid primary key default uuidv7(),
    tenant_id   uuid not null references tenant (id),
    step        text not null
                check (step in ('BUSINESS', 'TAX', 'BRANCH', 'REGISTER', 'PRODUCTS', 'STAFF')),
    status      text not null check (status in ('DONE', 'SKIPPED')),
    created_at  timestamptz not null default now(),
    created_by  uuid,
    updated_at  timestamptz,
    updated_by  uuid,
    version     bigint not null default 0,
    unique (tenant_id, step)
);

-- Each transaction sets app.tenant_id (TNT-02); a shop sees only its own progress (INV-01).
alter table onboarding_step enable row level security;
alter table onboarding_step force row level security;
create policy tenant_isolation on onboarding_step
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
