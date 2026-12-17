-- Enrolling a register (DEVC-03, offline-sync.html#bootstrap): the register app has only the code a
-- manager read out, not its shop, and row-level security shows retailos_app no shop's codes until
-- the shop is set. So the code is found by its hash as the schema's owner, as sign_in_account does
-- (V7): an unused, unexpired code's id, shop and register, nothing else. The rest of enrolling runs
-- as that shop, under row-level security, and uses the code up there.
create function enrollment_by_code(code_hash text)
    returns table (id uuid, tenant_id uuid, register_id uuid)
    language sql
    stable
    security definer
    set search_path = pg_catalog, public
as $$
    select e.id, e.tenant_id, e.register_id
      from device_enrollment e
     where e.code_hash = enrollment_by_code.code_hash
       and e.used_at is null
       and e.expires_at > now()
$$;

revoke execute on function enrollment_by_code(text) from public;
grant execute on function enrollment_by_code(text) to retailos_app;
