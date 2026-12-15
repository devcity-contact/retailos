-- Signing in by e-mail (AUTN-07, security.html#authn).
--
-- One account per e-mail across every shop: sign-in has only the e-mail and the password, so an
-- e-mail must find exactly one account. Someone with two shops uses two e-mail addresses. Compared
-- without case, like the per-shop index in V1, which stays.
create unique index app_user_email_unique on app_user (lower(email)) where email is not null;

-- The account an e-mail signs in to, before any shop is known: row-level security shows
-- retailos_app no shop's users until the shop is set, so this reads as the schema's owner. It
-- returns only what checking the password needs, for an active account that isn't archived; the
-- rest of sign-in runs under row-level security once the shop is known.
create function sign_in_account(email text)
    returns table (tenant_id uuid, user_id uuid, password_hash text, mfa_enabled boolean)
    language sql
    stable
    security definer
    set search_path = pg_catalog, public
as $$
    select u.tenant_id, u.id, u.password_hash, u.mfa_enabled
      from app_user u
     where lower(u.email) = lower(sign_in_account.email)
       and u.active
       and u.archived_at is null
$$;

revoke execute on function sign_in_account(text) from public;
grant execute on function sign_in_account(text) to retailos_app;
