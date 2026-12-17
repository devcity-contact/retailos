-- The shops scheduled jobs run for (CORE-13): every tenant that isn't suspended, in a stable order.
-- A job starts with no shop set, and row-level security then shows retailos_app no tenant at all, so
-- this reads as the schema's owner, as sign_in_account does (V7). It returns ids and nothing else;
-- each shop's work then runs under row-level security with that shop set (TenantJobRunner).
create function active_tenant_ids() returns setof uuid
    language sql
    stable
    security definer
    set search_path = pg_catalog, public
as $$
    select id from tenant where status <> 'SUSPENDED' order by id
$$;

revoke execute on function active_tenant_ids() from public;
grant execute on function active_tenant_ids() to retailos_app;
