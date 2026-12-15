#!/usr/bin/env bash
# Resets staging (DEPL-04, ../Doc/deployment.html#staging): recreates its database from nothing and
# loads the demo shops (infra/seed/demo.sql, TEST-06). Every row in staging is lost; Caddy's
# certificates, .env and the running image stay. Needs SSH access as the deploy user, like deploy.sh.
#
#   infra/staging/reset.sh <user@vm> [--yes]
#
#   --yes   don't ask; without it you type the staging domain to go on
#
# On the VM it stops the stack, removes the PostgreSQL volume, and brings the stack up again: the
# migration step applies every migration to the empty database and gives retailos_app its login
# (DEPL-03), and the backend starts once that has succeeded. Then demo.sql runs as the database's
# owner. Staging holds synthetic data only, so nothing is kept: never point this at production.
#
# DEPLOY_SSH_OPTIONS adds options to every ssh call, as for deploy.sh.
set -euo pipefail

usage="usage: reset.sh <user@vm> [--yes]"
target="${1:?$usage}"
shift
ask=true
while (($#)); do
  case "$1" in
    --yes) ask=false; shift ;;
    *) echo "$usage" >&2; exit 2 ;;
  esac
done

# shellcheck disable=SC2206 # options are split on spaces on purpose
ssh_options=(-o BatchMode=yes ${DEPLOY_SSH_OPTIONS:-})
# shellcheck disable=SC2029 # the commands are meant to run on the VM as written here
remote() { ssh "${ssh_options[@]}" "$target" "$@"; }
here="$(cd "$(dirname "$0")" && pwd)"

domain="$(remote sed -n 's/^STAGING_DOMAIN=//p' /opt/retailos/.env)"
if [[ -z "$domain" ]]; then
  echo "$target has no /opt/retailos/.env with STAGING_DOMAIN: is this the staging VM?" >&2
  exit 1
fi
if [[ "$ask" == true ]]; then
  if [[ ! -t 0 ]]; then
    echo "Not asking without a terminal: add --yes to reset $domain." >&2
    exit 2
  fi
  read -r -p "This deletes every row in staging ($domain). Type $domain to go on: " answer
  if [[ "$answer" != "$domain" ]]; then
    echo "Not reset." >&2
    exit 1
  fi
fi

echo "== Recreating the database on $domain"
remote 'bash -s' <<'REMOTE'
set -euo pipefail
cd /opt/retailos
[[ -f .env.image ]] || { echo "Nothing is deployed here yet: run deploy.sh first." >&2; exit 1; }
compose() { docker compose --env-file .env --env-file .env.image "$@"; }

# The backend goes first, so no request meets a half-made database.
compose stop backend
compose rm -sf backend migrate postgres
# Only the database's volume: Caddy's certificates stay, so Let's Encrypt isn't asked again.
volume="$(docker volume ls -q --filter label=com.docker.compose.project=retailos-staging \
  --filter label=com.docker.compose.volume=postgres-data)"
if [[ -n "$volume" ]]; then
  docker volume rm "$volume" >/dev/null
fi

if ! compose up -d --wait --wait-timeout 180; then
  echo "Staging didn't turn healthy on the new database. The last log lines:" >&2
  compose logs --tail 40 migrate >&2 || true
  compose logs --tail 80 backend >&2 || true
  exit 1
fi
REMOTE

echo "== Loading the demo shops"
remote 'cd /opt/retailos && docker compose --env-file .env --env-file .env.image exec -T postgres \
  psql --quiet --no-psqlrc -v ON_ERROR_STOP=1 -U retailos_migrator -d retailos' <"$here/../seed/demo.sql"
shops="$(remote 'cd /opt/retailos && docker compose --env-file .env --env-file .env.image exec -T postgres \
  psql --quiet --no-psqlrc -At -U retailos_migrator -d retailos -c "select count(*) from tenant"')"
echo "Staging reset: $shops shops, the demo data of infra/seed/README.md."
