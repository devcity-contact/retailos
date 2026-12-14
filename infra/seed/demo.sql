-- Demo data for local machines and staging (TEST-06, ../Doc/dev-guide.html#local-setup): two shops
-- with staff, products, stock and two weeks of sales, for the screens and the Try it checks. Never
-- for production. Load it with `pnpm seed`; `pnpm seed --reset` removes the two shops first.
--
--   Lanka Retail    general retail, Colombo (CMB01), registers R01 and R02
--   City Pharmacy   pharmacy, Kandy (KDY01), register R01, pharmacy module on, batches with expiry,
--                   including one near expiry, one expired and one recalled (blocked)
--
-- It runs as the database's owner, after the migrations, as one block: the two shops are loaded
-- together or not at all. If they are already there it changes nothing. The shops have fixed ids,
-- so links and notes can point at them; everything else gets new ids. The random choices (which
-- products, how many, cash or card) use a fixed seed, so every load looks the same.
--
-- Sales are consistent end to end: each has its lines, a payment, its receipt number in the
-- registry and a shift; every line takes stock from a batch by FEFO (earliest expiry first, never
-- an expired or blocked batch, INV-14) with a SALE movement, and the balances equal the ledger.

do $$
declare
    retail    constant uuid := '0190f0de-0000-7000-8000-000000000001';
    pharmacy  constant uuid := '0190f0de-0000-7000-8000-000000000002';
    today     constant date := (now() at time zone 'Asia/Colombo')::date;

    shops jsonb := $json$
    [
      {
        "id": "0190f0de-0000-7000-8000-000000000001",
        "name": "Lanka Retail (Pvt) Ltd",
        "vat": "114128890-7000",
        "plan": "BUSINESS",
        "branch": {"code": "CMB01", "name": "Colombo - Galle Road", "address": "123 Galle Road, Colombo 03"},
        "registers": ["R01", "R02"],
        "modules": [],
        "staff": [
          {"name": "Ruwan Fernando", "email": "owner@lanka-retail.demo", "role": "Owner"},
          {"name": "Dilini Perera", "email": "manager@lanka-retail.demo", "role": "Manager"},
          {"name": "Kasun Silva", "role": "Cashier"},
          {"name": "Nadeesha Jayasinghe", "role": "Cashier"},
          {"name": "Pradeep Kumara", "role": "Stock keeper"}
        ],
        "supplier": "Ceylon Wholesale Distributors",
        "customers": ["Anoma Wickramasinghe", "Tharindu Bandara"],
        "sales_per_day": 9,
        "products": [
          {"name": "Full cream milk powder 400 g", "category": "Groceries", "sku": "GRO-001", "unit": "Piece", "tax": "VAT standard", "price": "1150.00", "cost": "980.00", "qty": 120},
          {"name": "Samba rice 5 kg", "category": "Groceries", "sku": "GRO-002", "unit": "Piece", "tax": "VAT exempt", "price": "1450.00", "cost": "1280.00", "qty": 80},
          {"name": "Red lentils 1 kg", "category": "Groceries", "sku": "GRO-003", "unit": "Piece", "tax": "VAT exempt", "price": "420.00", "cost": "360.00", "qty": 100},
          {"name": "Ceylon black tea 400 g", "category": "Groceries", "sku": "GRO-004", "unit": "Piece", "tax": "VAT standard", "price": "890.00", "cost": "720.00", "qty": 90},
          {"name": "Cream crackers 190 g", "category": "Snacks", "sku": "SNK-001", "unit": "Piece", "tax": "VAT standard", "price": "260.00", "cost": "205.00", "qty": 150},
          {"name": "Chocolate biscuits 100 g", "category": "Snacks", "sku": "SNK-002", "unit": "Piece", "tax": "VAT standard", "price": "180.00", "cost": "140.00", "qty": 150},
          {"name": "Cola 1.5 L", "category": "Drinks", "sku": "DRK-001", "unit": "Piece", "tax": "VAT standard", "price": "390.00", "cost": "300.00", "qty": 120},
          {"name": "Mineral water 1.5 L", "category": "Drinks", "sku": "DRK-002", "unit": "Piece", "tax": "VAT standard", "price": "150.00", "cost": "105.00", "qty": 200},
          {"name": "Laundry soap bar 120 g", "category": "Household", "sku": "HOU-001", "unit": "Piece", "tax": "VAT standard", "price": "135.00", "cost": "100.00", "qty": 180},
          {"name": "Dish wash liquid 500 ml", "category": "Household", "sku": "HOU-002", "unit": "Piece", "tax": "VAT standard", "price": "480.00", "cost": "390.00", "qty": 70},
          {"name": "Toothpaste 120 g", "category": "Personal care", "sku": "PER-001", "unit": "Piece", "tax": "VAT standard", "price": "320.00", "cost": "250.00", "qty": 90},
          {"name": "Shampoo 180 ml", "category": "Personal care", "sku": "PER-002", "unit": "Piece", "tax": "VAT standard", "price": "650.00", "cost": "520.00", "qty": 60}
        ]
      },
      {
        "id": "0190f0de-0000-7000-8000-000000000002",
        "name": "City Pharmacy & Mart",
        "vat": "114556720-7000",
        "plan": "BUSINESS",
        "branch": {"code": "KDY01", "name": "Kandy - Dalada Veediya", "address": "45 Dalada Veediya, Kandy"},
        "registers": ["R01"],
        "modules": ["PHARMACY"],
        "staff": [
          {"name": "Dr. Shirani Rajapaksha", "email": "owner@city-pharmacy.demo", "role": "Owner"},
          {"name": "Mohamed Rizwan", "email": "pharmacist@city-pharmacy.demo", "role": "Pharmacist"},
          {"name": "Kavindi Herath", "role": "Cashier"},
          {"name": "Suresh Ekanayake", "email": "accounts@city-pharmacy.demo", "role": "Accountant"}
        ],
        "supplier": "Lanka Pharma Distributors",
        "customers": ["Malini Senanayake", "Ajith Gunawardena"],
        "sales_per_day": 7,
        "products": [
          {"name": "Paracetamol 500 mg", "category": "Medicine", "sku": "MED-001", "unit": "Strip", "tax": "VAT exempt", "price": "45.00", "cost": "28.00", "tracked": true,
           "batches": [{"lot": "PCM2501", "expires_in_days": 20, "qty": 40}, {"lot": "PCM2507", "expires_in_days": 400, "qty": 200}]},
          {"name": "Amoxicillin 250 mg", "category": "Medicine", "sku": "MED-002", "unit": "Strip", "tax": "VAT exempt", "price": "180.00", "cost": "120.00", "tracked": true,
           "batches": [{"lot": "AMX2411", "expires_in_days": -10, "qty": 15}, {"lot": "AMX2506", "expires_in_days": 300, "qty": 100}]},
          {"name": "Cetirizine 10 mg", "category": "Medicine", "sku": "MED-003", "unit": "Strip", "tax": "VAT exempt", "price": "95.00", "cost": "60.00", "tracked": true,
           "batches": [{"lot": "CTZ2503", "expires_in_days": 250, "qty": 120}]},
          {"name": "Metformin 500 mg", "category": "Medicine", "sku": "MED-004", "unit": "Strip", "tax": "VAT exempt", "price": "120.00", "cost": "80.00", "tracked": true,
           "batches": [{"lot": "MTF2502", "expires_in_days": 200, "qty": 60, "blocked": true}, {"lot": "MTF2508", "expires_in_days": 500, "qty": 150}]},
          {"name": "Oral rehydration salts", "category": "Medicine", "sku": "MED-005", "unit": "Piece", "tax": "VAT exempt", "price": "60.00", "cost": "38.00", "tracked": true,
           "batches": [{"lot": "ORS2504", "expires_in_days": 350, "qty": 150}]},
          {"name": "Vitamin C 500 mg", "category": "Vitamins", "sku": "VIT-001", "unit": "Strip", "tax": "VAT standard", "price": "250.00", "cost": "170.00", "tracked": true,
           "batches": [{"lot": "VTC2505", "expires_in_days": 450, "qty": 90}]},
          {"name": "Hand sanitiser 100 ml", "category": "Personal care", "sku": "PER-001", "unit": "Piece", "tax": "VAT standard", "price": "350.00", "cost": "240.00", "qty": 60},
          {"name": "Adhesive bandages (20)", "category": "First aid", "sku": "FAD-001", "unit": "Box", "tax": "VAT standard", "price": "220.00", "cost": "150.00", "qty": 50}
        ]
      }
    ]
    $json$;

    shop         jsonb;
    item         jsonb;
    lot          jsonb;
    t            uuid;
    v_branch     uuid;
    v_location   uuid;
    v_price_list uuid;
    v_supplier   uuid;
    v_receipt    uuid;
    v_keeper     uuid;
    v_owner      uuid;
    v_cash       uuid;
    v_card       uuid;
    v_category   uuid;
    v_product    uuid;
    v_sku        uuid;
    v_unit       uuid;
    v_tax        uuid;
    v_batch      uuid;
    v_register   uuid;
    v_shift      uuid;
    v_sale       uuid;
    v_line       uuid;
    v_user       uuid;
    v_rate       numeric(7,4);
    v_qty        numeric(14,3);
    v_price      numeric(19,4);
    v_line_total numeric(19,4);
    v_line_tax   numeric(19,4);
    v_subtotal   numeric(19,4);
    v_tax_total  numeric(19,4);
    v_cash_sales numeric(19,4);
    v_seq        bigint;
    v_at         timestamptz;
    v_day        date;
    v_lines      int;
    v_card_sale  boolean;
    reg          text;
    n            int;
    k            int;
    received_at  timestamptz := ((today - 21) + time '09:30') at time zone 'Asia/Colombo';
begin
    if exists (select from tenant where id in (retail, pharmacy)) then
        raise notice 'The demo shops are already loaded; pnpm seed --reset loads them again.';
        return;
    end if;
    perform setseed(0.42);

    create temp table demo_sku (
        tenant uuid, sku uuid, unit uuid, tax_rate_id uuid, rate numeric(7,4), price numeric(19,4)
    ) on commit drop;
    create temp table demo_staff (tenant uuid, id uuid, role text) on commit drop;

    for shop in select value from jsonb_array_elements(shops)
    loop
        t := (shop->>'id')::uuid;

        -- The business, as at sign-up: tenant, its roles, payment types, units and VAT (DB-11).
        -- The shop is set first, as the application's transactions do, so the script also works
        -- where row-level security applies to the owner (a managed staging database).
        perform set_config('app.tenant_id', t::text, true);
        insert into tenant (id, name, vat_number, status, plan, paid_until)
            values (t, shop->>'name', shop->>'vat', 'ACTIVE', shop->>'plan', today + 365);
        perform seed_tenant_reference_data(t);
        insert into tenant_module (tenant_id, module_key, enabled)
            select t, m, true from jsonb_array_elements_text(shop->'modules') m;

        insert into branch (tenant_id, code, name, address)
            values (t, shop->'branch'->>'code', shop->'branch'->>'name', shop->'branch'->>'address')
            returning id into v_branch;
        insert into register (tenant_id, branch_id, code)
            select t, v_branch, r from jsonb_array_elements_text(shop->'registers') r;
        insert into stock_location (tenant_id, branch_id, name)
            values (t, v_branch, 'Shop floor') returning id into v_location;
        insert into stock_location (tenant_id, branch_id, name) values (t, v_branch, 'Store room');

        -- Staff, each with their built-in role for every branch.
        for item in select value from jsonb_array_elements(shop->'staff')
        loop
            insert into app_user (tenant_id, full_name, email, mfa_enabled)
                values (t, item->>'name', item->>'email', item->>'role' = 'Owner')
                returning id into v_user;
            insert into user_role (tenant_id, user_id, role_id)
                select t, v_user, r.id from role r where r.tenant_id = t and r.name = item->>'role';
            insert into demo_staff values (t, v_user, item->>'role');
        end loop;
        select id into v_owner from demo_staff where tenant = t and role = 'Owner';
        select id into v_keeper from demo_staff
         where tenant = t and role in ('Stock keeper', 'Pharmacist') limit 1;

        insert into customer (tenant_id, name, phone)
            select t, c, '07' || lpad((floor(random() * 100000000))::bigint::text, 8, '0')
              from jsonb_array_elements_text(shop->'customers') c;

        select id into v_cash from tender_type where tenant_id = t and code = 'CASH';
        select id into v_card from tender_type where tenant_id = t and code = 'CARD';

        -- The catalog and its retail prices, from 30 days ago.
        insert into price_list (tenant_id, name) values (t, 'RETAIL') returning id into v_price_list;
        insert into supplier (tenant_id, name, terms_days)
            values (t, shop->>'supplier', 30) returning id into v_supplier;

        -- One delivery, three weeks ago, posted: it brings every batch in.
        insert into goods_receipt (tenant_id, supplier_id, branch_id, supplier_invoice_no, status,
                                   posted_at, posted_by, created_by)
            values (t, v_supplier, v_branch, 'INV-' || to_char(today - 21, 'YYYYMMDD'), 'POSTED',
                    received_at, v_keeper, v_keeper)
            returning id into v_receipt;

        for item in select value from jsonb_array_elements(shop->'products')
        loop
            insert into category (tenant_id, name) values (t, item->>'category')
                on conflict (tenant_id, parent_id, name) do nothing;
            select id into v_category from category
             where tenant_id = t and parent_id is null and name = item->>'category';
            select id, rate into v_tax, v_rate from tax_rate
             where tenant_id = t and name = item->>'tax';
            select id into v_unit from unit where tenant_id = t and name = item->>'unit';

            insert into product (tenant_id, category_id, name, batch_tracked, tax_rate_id)
                values (t, v_category, item->>'name', coalesce((item->>'tracked')::boolean, false), v_tax)
                returning id into v_product;
            insert into sku (tenant_id, product_id, sku_code, base_unit_id, reorder_level)
                values (t, v_product, item->>'sku', v_unit, 10)
                returning id into v_sku;
            insert into barcode (tenant_id, sku_id, code, type)
                values (t, v_sku, '479' || lpad((floor(random() * 1000000000))::bigint::text, 10, '0'),
                        'EAN13');
            insert into price_list_item (tenant_id, price_list_id, sku_id, unit_id, price, valid_from)
                values (t, v_price_list, v_sku, v_unit, (item->>'price')::numeric,
                        (today - 30)::timestamp at time zone 'Asia/Colombo');
            insert into demo_sku values (t, v_sku, v_unit, v_tax, v_rate, (item->>'price')::numeric);

            -- Its batches: those listed, or one without a lot number for an untracked product.
            for lot in
                select value from jsonb_array_elements(
                    coalesce(item->'batches', jsonb_build_array(jsonb_build_object('qty', item->'qty'))))
            loop
                insert into batch (tenant_id, sku_id, location_id, batch_no, expiry_date, unit_cost, status)
                    values (t, v_sku, v_location, lot->>'lot',
                            today + (lot->>'expires_in_days')::int, (item->>'cost')::numeric,
                            case when (lot->>'blocked')::boolean then 'BLOCKED' else 'OPEN' end)
                    returning id into v_batch;
                insert into goods_receipt_line (tenant_id, receipt_id, sku_id, batch_no, expiry_date,
                                                qty, unit_id, unit_cost, batch_id, created_by)
                    values (t, v_receipt, v_sku, lot->>'lot', today + (lot->>'expires_in_days')::int,
                            (lot->>'qty')::numeric, v_unit, (item->>'cost')::numeric, v_batch, v_keeper);
                insert into stock_movement (tenant_id, batch_id, location_id, sku_id, type, qty, unit_cost,
                                            ref_type, ref_id, occurred_at, created_by)
                    values (t, v_batch, v_location, v_sku, 'RECEIPT', (lot->>'qty')::numeric,
                            (item->>'cost')::numeric, 'GRN', v_receipt, received_at, v_keeper);
                insert into stock_balance (tenant_id, batch_id, sku_id, location_id, on_hand, updated_at)
                    values (t, v_batch, v_sku, v_location, (lot->>'qty')::numeric, received_at);
            end loop;
        end loop;

        -- Two weeks of sales, today included, on every register: one shift a day per register.
        for v_day in select generate_series(today - 13, today, interval '1 day')::date
        loop
            for reg in select value from jsonb_array_elements_text(shop->'registers')
            loop
                select id into v_register from register
                 where tenant_id = t and branch_id = v_branch and code = reg;
                select id into v_user from demo_staff
                 where tenant = t and role in ('Cashier', 'Pharmacist') order by random() limit 1;
                insert into cash_session (tenant_id, register_id, opened_by, opened_at, business_date,
                                          opening_float, status, created_by)
                    values (t, v_register, v_user, (v_day + time '08:00') at time zone 'Asia/Colombo',
                            v_day, 5000, 'OPEN', v_user)
                    returning id into v_shift;
                v_cash_sales := 0;

                for n in 1 .. (shop->>'sales_per_day')::int - (random() * 3)::int
                loop
                    v_sale := uuidv7();
                    v_at := (v_day + time '08:30' + make_interval(mins => n * 50 + (random() * 30)::int))
                            at time zone 'Asia/Colombo';
                    update register set last_receipt_seq = last_receipt_seq + 1
                     where id = v_register returning last_receipt_seq into v_seq;
                    v_subtotal := 0;
                    v_tax_total := 0;
                    v_lines := 1 + (random() * 2)::int;

                    -- The sale row first, with its totals filled in once its lines are known:
                    -- sales are append-only for the application, not for this script's owner.
                    insert into sale (id, tenant_id, branch_id, register_id, cash_session_id, receipt_no,
                                      receipt_seq, status, price_list_id, subtotal, tax_total, grand_total,
                                      completed_at, business_date, cashier_id, register_app_ver,
                                      created_at, created_by)
                        values (v_sale, t, v_branch, v_register, v_shift,
                                format('%s-%s-%s', shop->'branch'->>'code', reg, lpad(v_seq::text, 6, '0')),
                                v_seq, 'COMPLETED', v_price_list, 0, 0, 0, v_at, v_day, v_user, '1.0.0',
                                v_at, v_user);
                    insert into receipt_registry (tenant_id, register_id, receipt_seq, sale_id,
                                                  business_date, created_by)
                        values (t, v_register, v_seq, v_sale, v_day, v_user);

                    for k in 1 .. v_lines
                    loop
                        -- A product with sellable stock on that day, then its batch by FEFO (INV-14).
                        select s.sku, s.unit, s.tax_rate_id, s.rate, s.price, b.id
                          into v_sku, v_unit, v_tax, v_rate, v_price, v_batch
                          from demo_sku s
                          join batch b on b.tenant_id = t and b.sku_id = s.sku
                          join stock_balance sb on sb.tenant_id = t and sb.batch_id = b.id
                         where s.tenant = t and b.status = 'OPEN' and sb.on_hand >= 3
                           and (b.expiry_date is null or b.expiry_date > v_day)
                           and not exists (select from sale_line l
                                            where l.tenant_id = t and l.sale_id = v_sale
                                              and l.business_date = v_day and l.sku_id = s.sku)
                         order by random()
                         limit 1;
                        exit when v_sku is null;
                        select b.id into v_batch
                          from batch b join stock_balance sb on sb.tenant_id = t and sb.batch_id = b.id
                         where b.tenant_id = t and b.sku_id = v_sku and b.status = 'OPEN'
                           and sb.on_hand >= 3 and (b.expiry_date is null or b.expiry_date > v_day)
                         order by b.expiry_date nulls last, b.id
                         limit 1;

                        v_qty := 1 + (random() * 2)::int;
                        v_line_total := v_price * v_qty;
                        v_line_tax := round(v_line_total * v_rate / (100 + v_rate), 2);
                        v_line := uuidv7();
                        insert into sale_line (id, tenant_id, sale_id, line_no, sku_id, qty, unit_id,
                                               base_qty, unit_price, tax_rate_id, tax_rate, tax_amount,
                                               line_total, business_date, created_at, created_by)
                            values (v_line, t, v_sale, k, v_sku, v_qty, v_unit, v_qty, v_price, v_tax,
                                    v_rate, v_line_tax, v_line_total, v_day, v_at, v_user);
                        insert into sale_line_allocation (tenant_id, sale_line_id, business_date, batch_id,
                                                          qty, unit_cost, created_by)
                            select t, v_line, v_day, v_batch, v_qty, b.unit_cost, v_user
                              from batch b where b.id = v_batch;
                        insert into stock_movement (tenant_id, batch_id, location_id, sku_id, type, qty,
                                                    unit_cost, ref_type, ref_id, occurred_at, created_by)
                            select t, v_batch, v_location, v_sku, 'SALE', -v_qty, b.unit_cost, 'SALE',
                                   v_sale, v_at, v_user
                              from batch b where b.id = v_batch;
                        update stock_balance set on_hand = on_hand - v_qty, updated_at = v_at,
                                                 version = version + 1
                         where tenant_id = t and batch_id = v_batch;
                        v_subtotal := v_subtotal + v_line_total;
                        v_tax_total := v_tax_total + v_line_tax;
                        v_sku := null;
                    end loop;

                    update sale set subtotal = v_subtotal, tax_total = v_tax_total,
                                    grand_total = v_subtotal
                     where id = v_sale and business_date = v_day;

                    -- Paid in cash, or by card with only the slip's last four digits (INV-11).
                    v_card_sale := random() < 0.3;
                    insert into payment (tenant_id, sale_id, business_date, tender_id, amount,
                                         reference, created_at, created_by)
                        values (t, v_sale, v_day, case when v_card_sale then v_card else v_cash end,
                                greatest(v_subtotal, 0.01),
                                case when v_card_sale then lpad((floor(random() * 10000))::int::text, 4, '0') end,
                                v_at, v_user);
                    if not v_card_sale then
                        v_cash_sales := v_cash_sales + v_subtotal;
                    end if;
                end loop;

                -- Past shifts are closed and approved, counted to the rupee; today's stays open.
                if v_day < today then
                    update cash_session
                       set status = 'APPROVED',
                           closed_at = (v_day + time '20:30') at time zone 'Asia/Colombo',
                           closed_by = opened_by,
                           expected_cash = opening_float + v_cash_sales,
                           counted_cash = opening_float + v_cash_sales,
                           approved_by = v_owner,
                           updated_at = (v_day + time '20:45') at time zone 'Asia/Colombo',
                           updated_by = v_owner,
                           version = version + 1
                     where id = v_shift;
                else
                    update cash_session set expected_cash = opening_float + v_cash_sales
                     where id = v_shift;
                end if;
            end loop;
        end loop;
    end loop;

    perform set_config('app.tenant_id', '', true);
    raise notice 'Loaded the demo shops: Lanka Retail (general retail) and City Pharmacy (pharmacy).';
end
$$;
