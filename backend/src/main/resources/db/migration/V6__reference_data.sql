-- DB-11: the reference data every shop starts with (../Doc/security.html#rbac,
-- ../Doc/data-dictionary.html): the system's permissions, the six built-in roles and what each may
-- do, payment types, common units and Sri Lanka's VAT rates.
--
-- Roles, payment types, units and tax rates belong to one shop and sit behind row-level security,
-- so they are created per shop when it signs up (BIZ-01), not once here: this migration adds the
-- functions that do it. A shop may then edit, archive or add to its copy; built-in roles are
-- copied, never edited (dd:role).

-- ---- The permission catalog ------------------------------------------------------------------

-- Every permission the system checks, as in the matrix of security.html#rbac. AUTZ-01's catalog in
-- code is tested against this list, so the two can't drift apart.
create function system_permissions() returns setof text
    language sql
    immutable
as $$
    select unnest(array[
        'sale.create',
        'sale.discount.within_limit',
        'sale.discount.override',
        'sale.void_open',
        'refund.create.within_limit',
        'refund.create.above_limit',
        'price.override_at_till',
        'cash.drawer.no_sale',
        'shift.open_close',
        'shift.review_variance',
        'exception.resolve',
        'stock.receive',
        'stock.adjust',
        'batch.block',
        'catalog.edit',
        'price.edit',
        'customer.edit',
        'customer.credit.manage',
        'report.view',
        'report.view_profit',
        'tax.documents.view',
        'tax.documents.issue',
        'user.manage',
        'device.manage',
        'tenant.settings',
        'tenant.modules',
        'audit.view'
    ])
$$;

-- ---- A shop's starting reference data --------------------------------------------------------

-- Gives a shop its starting reference data. Runs as the caller, for the tenant the transaction is
-- set to (TNT-02): row-level security applies as usual, and one shop can never seed another.
-- Safe to run again: what exists is left as it is, so a shop's own changes survive.
create function seed_tenant_reference_data(tenant uuid) returns void
    language plpgsql
    set search_path = pg_catalog, public
as $$
declare
    -- Each built-in role and its permissions (security.html#rbac). Limits written in the matrix
    -- (a cashier voids only their own open sale, a stock keeper adjusts up to a limit, a manager
    -- manages users of their branch) are checked in code; the branch through user_role.branch_id.
    roles jsonb := '{
        "Owner": "*",
        "Manager": ["sale.create", "sale.discount.within_limit", "sale.discount.override",
                    "sale.void_open", "refund.create.within_limit", "refund.create.above_limit",
                    "price.override_at_till", "cash.drawer.no_sale", "shift.open_close",
                    "shift.review_variance", "exception.resolve", "stock.receive", "stock.adjust",
                    "batch.block", "catalog.edit", "price.edit", "customer.edit",
                    "customer.credit.manage", "report.view", "report.view_profit",
                    "tax.documents.view", "tax.documents.issue", "user.manage", "device.manage",
                    "audit.view"],
        "Cashier": ["sale.create", "sale.discount.within_limit", "sale.void_open",
                    "refund.create.within_limit", "shift.open_close", "customer.edit"],
        "Stock keeper": ["stock.receive", "stock.adjust", "catalog.edit"],
        "Pharmacist": ["sale.create", "sale.discount.within_limit", "sale.void_open",
                       "refund.create.within_limit", "shift.open_close", "stock.receive",
                       "batch.block", "customer.edit"],
        "Accountant": ["customer.credit.manage", "report.view", "report.view_profit",
                       "tax.documents.view", "tax.documents.issue", "audit.view"]
    }';
    role_name text;
    grants    jsonb;
    the_role  uuid;
    unknown   text;
begin
    if tenant is distinct from nullif(current_setting('app.tenant_id', true), '')::uuid then
        raise exception 'set app.tenant_id to % before seeding it (TNT-02)', tenant;
    end if;

    for role_name, grants in select key, value from jsonb_each(roles)
    loop
        insert into role (tenant_id, name, builtin) values (tenant, role_name, true)
            on conflict (tenant_id, name) do nothing;
        select r.id into the_role from role r where r.tenant_id = tenant and r.name = role_name;

        if grants = '"*"'::jsonb then
            insert into role_permission (tenant_id, role_id, permission)
                select tenant, the_role, p from system_permissions() p
                on conflict do nothing;
        else
            select g into unknown from jsonb_array_elements_text(grants) g
             where g not in (select system_permissions()) limit 1;
            if unknown is not null then
                raise exception 'role % grants % which is not a system permission', role_name, unknown;
            end if;
            insert into role_permission (tenant_id, role_id, permission)
                select tenant, the_role, g from jsonb_array_elements_text(grants) g
                on conflict do nothing;
        end if;
    end loop;

    -- How customers pay (dd:tender_type). Credit needs a named customer with an account (BR-07).
    insert into tender_type (tenant_id, code, name) values
        (tenant, 'CASH', 'Cash'),
        (tenant, 'CARD', 'Card'),
        (tenant, 'LANKAQR', 'LankaQR'),
        (tenant, 'CREDIT', 'Customer credit')
        on conflict (tenant_id, code) do nothing;

    -- Common units (dd:unit): counted units with no decimals, weights and volumes to 3.
    insert into unit (tenant_id, name, symbol, decimals) values
        (tenant, 'Piece', 'pcs', 0),
        (tenant, 'Strip', 'strip', 0),
        (tenant, 'Box', 'box', 0),
        (tenant, 'Pack', 'pack', 0),
        (tenant, 'Kilogram', 'kg', 3),
        (tenant, 'Gram', 'g', 0),
        (tenant, 'Litre', 'L', 3),
        (tenant, 'Millilitre', 'ml', 0)
        on conflict (tenant_id, name) do nothing;

    -- Sri Lanka VAT (dd:tax_rate, BR-11): 18% standard from 1 January 2024, plus zero-rated and
    -- exempt supplies, which both charge nothing but are reported apart. A change is a new row
    -- with its own start date (TAXR-03), never an edit.
    insert into tax_rate (tenant_id, name, rate, valid_from) values
        (tenant, 'VAT standard', 18, date '2024-01-01'),
        (tenant, 'VAT zero-rated', 0, date '2024-01-01'),
        (tenant, 'VAT exempt', 0, date '2024-01-01')
        on conflict (tenant_id, name, valid_from) do nothing;
end
$$;

revoke execute on function seed_tenant_reference_data(uuid) from public;
grant execute on function seed_tenant_reference_data(uuid) to retailos_app;
