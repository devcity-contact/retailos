#!/usr/bin/env bash
# Staging stack test (DEPL-01): brings infra/staging/compose.yml up on this machine, the way the
# staging VM runs it, with the backend image from image-build.sh and STAGING_DOMAIN=localhost (Caddy
# then uses its own local certificates). It checks, through Caddy over HTTPS, that the API answers,
# that HTTP redirects to HTTPS, that the admin site serves its single-page app, that Actuator isn't
# reachable, that only Caddy publishes ports, that the migration step (DEPL-03) ran first and the
# backend connects as retailos_app, and that file storage (CATL-07) is reachable as files.<domain>
# but refuses what isn't signed.
set -euo pipefail
source "$(dirname "$0")/lib.sh"

project="retailos-staging-test-$$"
http_port=18080
https_port=18443
work="$(mktemp -d)"

# The project directory is a scratch folder with the Caddyfile and a stand-in admin app, so
# nothing is written into the repository.
cp "$REPO_ROOT/infra/staging/Caddyfile" "$work/Caddyfile"
mkdir -p "$work/admin/current"
echo '<!doctype html><title>RetailOS admin</title><p>staging-test admin</p>' >"$work/admin/current/index.html"
cat >"$work/.env" <<EOF
STAGING_DOMAIN=localhost
DB_MIGRATION_PASSWORD=$(openssl rand -hex 16)
DB_PASSWORD=$(openssl rand -hex 16)
JWT_SIGNING_KEY=$(openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 | openssl pkcs8 -topk8 -nocrypt -outform DER | openssl base64 -A)
MFA_ENCRYPTION_KEY=$(openssl rand -base64 32)
S3_SECRET_KEY=$(openssl rand -hex 32)
BACKEND_IMAGE=$BACKEND_IMAGE
BACKEND_MEMORY=1g
HTTP_PORT=$http_port
HTTPS_PORT=$https_port
EOF

compose() {
  docker compose -p "$project" -f "$(host_path "$REPO_ROOT/infra/staging/compose.yml")" \
    --project-directory "$(host_path "$work")" --env-file "$(host_path "$work/.env")" "$@"
}
cleanup() {
  compose down -v --remove-orphans >/dev/null 2>&1 || true
  rm -rf "$work"
}
fail() {
  echo "::error::Staging stack test: $1"
  echo "--- logs ---"
  compose logs --tail 60 2>&1 || true
  exit 1
}
trap cleanup EXIT

compose config --quiet || fail "compose.yml doesn't parse."
compose up -d --wait --wait-timeout 240 || fail "the stack didn't turn healthy."
echo "Stack is up and healthy"

# https://<host>:<port><path> through Caddy, with the name resolved to this machine.
fetch() {
  local host="$1" path="$2"
  shift 2
  curl -sk --resolve "$host:$https_port:127.0.0.1" "$@" "https://$host:$https_port$path"
}

# Caddy marks the backend healthy within a few seconds of it being ready.
body=""
for _ in $(seq 1 30); do
  body="$(fetch api.localhost /v3/api-docs/api || true)"
  grep -q '"RetailOS API"' <<<"$body" && break
  sleep 2
done
grep -q '"RetailOS API"' <<<"$body" || fail "https://api.localhost doesn't serve the OpenAPI document."
echo "API answers through Caddy over HTTPS"

code="$(fetch api.localhost /actuator/health -o /dev/null -w '%{http_code}')"
[[ "$code" == 404 ]] || fail "Actuator answers through Caddy ($code for /actuator/health)."
echo "No Actuator through Caddy ($code for /actuator/health)"

code="$(curl -s -o /dev/null -w '%{http_code}' --resolve "api.localhost:$http_port:127.0.0.1" "http://api.localhost:$http_port/")"
[[ "$code" == 308 ]] || fail "HTTP doesn't redirect to HTTPS ($code)."
echo "HTTP redirects to HTTPS ($code)"

body="$(fetch admin.localhost /settings/users)"
grep -q 'staging-test admin' <<<"$body" || fail "the admin site doesn't serve index.html for an app route."
echo "Admin site serves the app for any route"

# File storage (CATL-07): Caddy reaches it, and the storage refuses a request that isn't signed.
code="$(fetch files.localhost /retailos-staging/ -o /dev/null -w '%{http_code}')"
[[ "$code" == 403 ]] || fail "files.localhost doesn't refuse an unsigned request ($code)."
echo "File storage answers through Caddy and refuses unsigned requests ($code)"

while read -r service ports; do
  if [[ "$service" != caddy && "$ports" == *"->"* ]]; then
    fail "$service publishes a port ($ports); only Caddy may."
  fi
done < <(docker ps --filter "label=com.docker.compose.project=$project" \
  --format '{{.Label "com.docker.compose.service"}} {{.Ports}}')
echo "Only Caddy publishes ports"

# The migration step (DEPL-03) ended successfully, and the backend is connected as retailos_app.
migrate_id="$(compose ps -a -q migrate)"
[[ "$(docker inspect -f '{{.State.ExitCode}}' "$migrate_id")" == 0 ]] || fail "the migration step didn't exit with 0."
app_connections="$(compose exec -T postgres psql -U retailos_migrator -d retailos -tAc \
  "select count(*) from pg_stat_activity where usename = 'retailos_app'")"
[[ "$app_connections" -gt 0 ]] || fail "the backend isn't connected as retailos_app."
echo "Migration step exited with 0; the backend is connected as retailos_app"

for service in backend caddy s3; do
  id="$(compose ps -q "$service")"
  [[ "$(docker inspect -f '{{.HostConfig.ReadonlyRootfs}}' "$id")" == true ]] ||
    fail "$service doesn't run with a read-only filesystem."
done
echo "Backend, Caddy and the storage run read-only"
echo "Staging stack test passed: $BACKEND_IMAGE"
