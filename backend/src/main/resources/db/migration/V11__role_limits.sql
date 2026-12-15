-- Limits per role (AUTZ-05, security.html#rbac, A-32): how far a role's holders may go on their own
-- before a manager approves. Later stages check them: discounts at the till (BR-01, PRCE-04),
-- refunds (RTRN-02) and stock adjustments (STCK-07). A role without a row has the strictest limits:
-- no discount, refund or adjustment above zero without a manager.
--
-- A person holding several roles in a branch gets the most generous of them. People who may
-- approve (sale.discount.override, refund.create.above_limit) aren't held to these at all.

create table role_limit (
    tenant_id            uuid not null,
    role_id              uuid not null,
    -- The largest discount on a line: percent, and amount (null: only the percent applies).
    discount_max_pct     numeric(5,2) not null default 0 check (discount_max_pct between 0 and 100),
    discount_max_amount  numeric(19,4) check (discount_max_amount >= 0),
    -- Above the limit: PIN (a manager approves) or NO (not allowed).
    discount_above       text not null default 'PIN' check (discount_above in ('PIN', 'NO')),
    -- The largest refund on one return (null: no limit).
    refund_max_amount    numeric(19,4) default 0 check (refund_max_amount >= 0),
    -- The largest stock adjustment, valued at cost (null: no limit).
    adjust_max_value     numeric(19,4) default 0 check (adjust_max_value >= 0),
    created_at           timestamptz not null default now(),
    created_by           uuid,
    updated_at           timestamptz,
    updated_by           uuid,
    version              bigint not null default 0,
    primary key (tenant_id, role_id),
    foreign key (tenant_id, role_id) references role (tenant_id, id) on delete cascade
);

alter table role_limit enable row level security;
alter table role_limit force row level security;
create policy tenant_isolation on role_limit
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- The built-in roles' limits (the A-32 prototype's defaults), for a shop and its built-in roles.
create function seed_role_limits(tenant uuid) returns void
    language plpgsql
    set search_path = pg_catalog, public
as $$
begin
    if tenant is distinct from nullif(current_setting('app.tenant_id', true), '')::uuid then
        raise exception 'set app.tenant_id to % before seeding it (TNT-02)', tenant;
    end if;
    insert into role_limit (tenant_id, role_id, discount_max_pct, discount_max_amount,
                            discount_above, refund_max_amount, adjust_max_value)
    select r.tenant_id, r.id, l.pct, l.amount, l.above, l.refund, l.adjust
      from role r
      join (values
            ('Owner',        100.00, null::numeric, 'PIN', null::numeric, null::numeric),
            ('Manager',       30.00, 20000,         'PIN', null,          null),
            ('Cashier',       10.00, 2000,          'PIN', 2000,          0),
            ('Pharmacist',    10.00, 3000,          'PIN', 2000,          0),
            ('Stock keeper',   0.00, 0,             'NO',  0,             5000),
            ('Accountant',     0.00, 0,             'NO',  0,             0)
           ) as l (name, pct, amount, above, refund, adjust) on l.name = r.name
     where r.tenant_id = tenant and r.builtin
    on conflict (tenant_id, role_id) do nothing;
end
$$;

revoke execute on function seed_role_limits(uuid) from public;
grant execute on function seed_role_limits(uuid) to retailos_app;

-- A new shop gets the limits with its built-in roles: the reference data seeding (V6) now runs
-- under its old name, and the seeding sign-up calls does both.
alter function seed_tenant_reference_data(uuid) rename to seed_tenant_roles_and_reference_data;

create function seed_tenant_reference_data(tenant uuid) returns void
    language plpgsql
    set search_path = pg_catalog, public
as $$
begin
    perform seed_tenant_roles_and_reference_data(tenant);
    perform seed_role_limits(tenant);
end
$$;

revoke execute on function seed_tenant_reference_data(uuid) from public;
grant execute on function seed_tenant_reference_data(uuid) to retailos_app;

-- Shops seeded before this: their built-in roles get the defaults (the owner login bypasses RLS).
insert into role_limit (tenant_id, role_id, discount_max_pct, discount_max_amount,
                        discount_above, refund_max_amount, adjust_max_value)
select r.tenant_id, r.id, l.pct, l.amount, l.above, l.refund, l.adjust
  from role r
  join (values
        ('Owner',        100.00, null::numeric, 'PIN', null::numeric, null::numeric),
        ('Manager',       30.00, 20000,         'PIN', null,          null),
        ('Cashier',       10.00, 2000,          'PIN', 2000,          0),
        ('Pharmacist',    10.00, 3000,          'PIN', 2000,          0),
        ('Stock keeper',   0.00, 0,             'NO',  0,             5000),
        ('Accountant',     0.00, 0,             'NO',  0,             0)
       ) as l (name, pct, amount, above, refund, adjust) on l.name = r.name
 where r.builtin
on conflict (tenant_id, role_id) do nothing;
