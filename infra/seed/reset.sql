-- Removes the two demo shops of demo.sql, and only them, so `pnpm seed --reset` can load them
-- again (TEST-06). Local only: it switches off foreign-key checks for its own transaction
-- (session_replication_role = replica), which needs the local database's superuser login. A
-- staging database is recreated instead (DEPL-04). Other shops are never touched.

do $$
declare
    demo  uuid[] := array['0190f0de-0000-7000-8000-000000000001',
                          '0190f0de-0000-7000-8000-000000000002']::uuid[];
    t     text;
    gone  bigint := 0;
    n     bigint;
begin
    -- Rows point at each other in every direction; with the checks off for this transaction the
    -- order doesn't matter, and every row of the two shops goes.
    perform set_config('session_replication_role', 'replica', true);
    for t in
        select c.relname from pg_class c join pg_namespace n on n.oid = c.relnamespace
         where n.nspname = 'public' and c.relkind in ('r', 'p') and not c.relispartition
           and exists (select from pg_attribute a where a.attrelid = c.oid
                          and a.attname = 'tenant_id' and not a.attisdropped)
    loop
        execute format('delete from %I where tenant_id = any($1)', t) using demo;
        get diagnostics n = row_count;
        gone := gone + n;
    end loop;
    delete from tenant where id = any(demo);
    raise notice 'Removed the demo shops (% rows).', gone;
end
$$;
