# Demo data

Two demo shops for your computer and for staging (TEST-06): for trying the screens, and for the
_Try it_ checks in `../Doc/build-order.html`. **Never load them into production.**

```sh
docker compose -f infra/docker-compose.yml up -d   # the local stack
./backend/gradlew -p backend bootRun               # once, so the database is migrated
pnpm seed                                          # load the demo shops
pnpm seed --reset                                  # remove them and load them again
```

`pnpm seed` runs [`demo.sql`](demo.sql) with `psql` inside the local PostgreSQL container, as the
database's owner. If the shops are already there it changes nothing. `--reset` first runs
[`reset.sql`](reset.sql), which removes the two demo shops and nothing else. `DemoDataIT` in the
backend loads both scripts in CI, so they keep working as the schema changes.

On **staging** the database is recreated instead (DEPL-04): every row goes, the migrations run on the
empty database, and the demo shops are loaded, with Caddy's certificates and the running image kept.
It needs SSH access to the VM, like `infra/staging/deploy.sh`, and asks you to type the staging domain:

```sh
infra/staging/reset.sh deploy@<staging-vm>
```

## What's in it

|           | Lanka Retail (Pvt) Ltd                                 | City Pharmacy & Mart                                                                        |
| --------- | ------------------------------------------------------ | ------------------------------------------------------------------------------------------- |
| Kind      | General retail, Business plan                          | Pharmacy, Business plan, pharmacy module on                                                 |
| Tenant id | `0190f0de-0000-7000-8000-000000000001`                 | `0190f0de-0000-7000-8000-000000000002`                                                      |
| Branch    | `CMB01` Colombo, Galle Road                            | `KDY01` Kandy, Dalada Veediya                                                               |
| Registers | `R01`, `R02`                                           | `R01`                                                                                       |
| Staff     | Owner, Manager, 2 Cashiers, Stock keeper               | Owner, Pharmacist, Cashier, Accountant                                                      |
| Products  | 12 groceries, snacks, drinks, household, personal care | 8: 6 medicines and vitamins with batches and expiry dates, plus first aid and personal care |
| Stock     | One posted delivery three weeks ago                    | The same, plus one batch near expiry (20 days), one expired and one recalled (blocked)      |
| Sales     | Two weeks, about 8 a day per register                  | Two weeks, about 6 a day                                                                    |

Both shops also have the built-in roles and their permissions, cash, card, LankaQR and customer
credit, the common units and Sri Lanka VAT (from `seed_tenant_reference_data`, DB-11), a supplier,
two customers and a RETAIL price list.

The sales are consistent end to end: each has lines, a payment (cash, or card with only a slip's
last four digits), its receipt number in the registry and a shift. Every line took its stock from a
batch by FEFO (never an expired or blocked batch), the balances equal the stock ledger, past shifts
are closed and approved, and today's shift on each register is still open. Random choices use a
fixed seed, so every load looks the same.

## Logins

None yet. Signing in arrives with the authentication tasks (AUTN-01, AUTN-07 and AUTN-16 for staff
PINs), and enrolling a register with DEVC-02 and DEVC-03. The staff already have their roles, and
the owners, the manager, the pharmacist and the accountant have the e-mail addresses they'll sign
in with (`owner@lanka-retail.demo`, `owner@city-pharmacy.demo` …). Those tasks add their demo
passwords, PINs and enrolment codes here.
