-- One-time links e-mailed to a person (AUTN-14, AUTN-15, security.html#authn): a password reset, or
-- an invitation to set a first password. The link carries a random token; only its SHA-256 is kept
-- here, so a copy of the database can't be used to sign in. A link works once, until it expires.
create table account_link (
    id          uuid primary key default uuidv7(),
    tenant_id   uuid not null references tenant (id),
    user_id     uuid not null,
    purpose     text not null check (purpose in ('PASSWORD_RESET', 'INVITATION')),
    -- SHA-256 of the token, hex; never the token.
    token_hash  text not null unique,
    expires_at  timestamptz not null,
    -- When it was used, or replaced by a newer link; null while it can still be used.
    used_at     timestamptz,
    created_at  timestamptz not null default now(),
    created_by  uuid,
    foreign key (tenant_id, user_id) references app_user (tenant_id, id)
);
create index account_link_by_user on account_link (tenant_id, user_id, purpose);

-- Each transaction sets app.tenant_id (TNT-02); a link is seen only by its own shop (INV-01).
alter table account_link enable row level security;
alter table account_link force row level security;
create policy tenant_isolation on account_link
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Reports have no use for sign-in links.
revoke all on account_link from retailos_reporting;
