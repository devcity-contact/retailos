// Loads the demo shops into the local database (TEST-06): `pnpm seed`, or `pnpm seed --reset` to
// remove them first and load them again. See infra/seed/README.md for what's in them.
//
// It runs infra/seed/*.sql with psql inside the local stack's PostgreSQL container, as the
// database's owner, so it needs `docker compose -f infra/docker-compose.yml up -d` and a backend
// that has started once, so the migrations have run. Never point it at production.
import { spawnSync } from "node:child_process";
import { existsSync, readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const root = fileURLToPath(new URL("..", import.meta.url));
const reset = process.argv.includes("--reset");

// The same login the local stack uses: infra/.env if there is one, else its defaults.
const settings = { POSTGRES_USER: "retailos", POSTGRES_DB: "retailos" };
const envFile = `${root}infra/.env`;
if (existsSync(envFile)) {
  for (const line of readFileSync(envFile, "utf8").split(/\r?\n/)) {
    const match = /^\s*(POSTGRES_USER|POSTGRES_DB)\s*=\s*(.*?)\s*$/.exec(line);
    if (match) settings[match[1]] = match[2];
  }
}

/** Runs SQL with psql in the container; stops the script with psql's message if it fails. */
function psql(sql, { quiet = false } = {}) {
  const result = spawnSync(
    "docker",
    [
      "compose",
      "-f",
      `${root}infra/docker-compose.yml`,
      "exec",
      "-T",
      "postgres",
      "psql",
      "-v",
      "ON_ERROR_STOP=1",
      "-q",
      "-tA",
      "-U",
      settings.POSTGRES_USER,
      "-d",
      settings.POSTGRES_DB,
    ],
    { input: sql, encoding: "utf8" },
  );
  if (result.error || result.status !== 0) {
    const reason = result.error?.message ?? result.stderr.trim();
    console.error(`Seeding failed: ${reason}`);
    console.error(
      "Is the local stack up (docker compose -f infra/docker-compose.yml up -d) and has the" +
        " backend started once, so the database is migrated?",
    );
    process.exit(1);
  }
  if (!quiet && result.stderr.trim())
    console.log(result.stderr.trim().replace(/^psql:.*NOTICE:\s*/gm, ""));
  return result.stdout.trim();
}

const migrated = psql("select to_regprocedure('seed_tenant_reference_data(uuid)') is not null;", {
  quiet: true,
});
if (migrated !== "t") {
  console.error(
    "The database isn't migrated yet: start the backend once" +
      " (./backend/gradlew -p backend bootRun), then run pnpm seed again.",
  );
  process.exit(1);
}

if (reset) psql(readFileSync(`${root}infra/seed/reset.sql`, "utf8"));
psql(readFileSync(`${root}infra/seed/demo.sql`, "utf8"));

console.log(
  psql(
    `select string_agg(format('%s: %s staff, %s products, %s sales', t.name,
        (select count(*) from app_user u where u.tenant_id = t.id),
        (select count(*) from product p where p.tenant_id = t.id),
        (select count(*) from sale s where s.tenant_id = t.id)), E'\\n' order by t.name)
       from tenant t
      where t.id in ('0190f0de-0000-7000-8000-000000000001', '0190f0de-0000-7000-8000-000000000002');`,
    { quiet: true },
  ),
);
