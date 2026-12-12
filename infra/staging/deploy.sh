#!/usr/bin/env bash
# Deploys to staging (DEPL-01, DEPL-02; ../Doc/deployment.html#staging): CI runs it after every
# merge to main, and you can run it from your computer. Needs SSH access as the deploy user that
# bootstrap.sh created.
#
#   infra/staging/deploy.sh <user@vm> [--image <image@sha256:digest>] [--admin <dist-dir>] [--no-url-check]
#
#   --image   the backend image, named by digest as the image push in CI prints it, so staging runs
#             exactly the image that passed. Without it the image that runs now stays.
#   --admin   the admin web app's built files (apps/admin/dist). They go to a new release folder
#             and the site switches to it in one step; the last 3 releases are kept.
#   --no-url-check  skip the final check from here that https://api.<domain> answers
#
# Every run also copies compose.yml and the Caddyfile to /opt/retailos and brings the stack up,
# waiting until each container is healthy. If it doesn't turn healthy, the script shows the
# backend's log and goes back to the image that ran before.
#
# DEPLOY_SSH_OPTIONS adds options to every ssh and scp call, e.g. a key and a known_hosts file in CI:
#   DEPLOY_SSH_OPTIONS="-i key -o UserKnownHostsFile=known_hosts -o Port=2222"
set -euo pipefail

usage="usage: deploy.sh <user@vm> [--image <image@sha256:digest>] [--admin <dist-dir>] [--no-url-check]"
target="${1:?$usage}"
shift
image=""
admin=""
url_check=true
while (($#)); do
  case "$1" in
    --image) image="${2:?$usage}"; shift 2 ;;
    --admin) admin="${2:?$usage}"; shift 2 ;;
    --no-url-check) url_check=false; shift ;;
    *) echo "$usage" >&2; exit 2 ;;
  esac
done
if [[ -n "$image" && "$image" != *@sha256:* ]]; then
  echo "Name the image by digest (...@sha256:...), not by tag, so staging runs exactly what CI built." >&2
  exit 2
fi
if [[ -n "$admin" && ! -f "$admin/index.html" ]]; then
  echo "$admin has no index.html: give the admin app's build folder (apps/admin/dist)." >&2
  exit 2
fi

# shellcheck disable=SC2206 # options are split on spaces on purpose
ssh_options=(-o BatchMode=yes ${DEPLOY_SSH_OPTIONS:-})
# shellcheck disable=SC2029 # the commands are meant to run on the VM as written here
remote() { ssh "${ssh_options[@]}" "$target" "$@"; }

here="$(cd "$(dirname "$0")" && pwd)"
echo "== Copying compose.yml and Caddyfile to $target:/opt/retailos"
scp -q "${ssh_options[@]}" "$here/compose.yml" "$here/Caddyfile" "$target:/opt/retailos/"

if [[ -n "$admin" ]]; then
  # Sorts by time; the nanoseconds keep two deploys within one second apart.
  release="$(date -u +%Y%m%d-%H%M%S-%N)"
  echo "== Admin web app: release $release"
  # Unpacked into its own folder, then `current` points at it in one rename, so a visitor never
  # gets half of one release and half of another. Caddy serves /opt/retailos/admin/current.
  tar -C "$admin" -czf - . | remote "set -euo pipefail
    cd /opt/retailos/admin
    mkdir -p releases/$release
    tar -xzf - -C releases/$release
    ln -sfn releases/$release current.new
    mv -Tf current.new current
    ls -1d releases/* | sort -r | tail -n +4 | xargs -r rm -rf"
fi

echo "== Starting the stack${image:+ with $image}"
# The image goes over shell-quoted: ssh joins its arguments into one command line, which would drop
# an empty one.
# shellcheck disable=SC2087 # the here-document runs on the VM, with the image as its argument
remote "bash -s -- $(printf '%q' "$image")" <<'REMOTE'
set -euo pipefail
image="${1:-}"
cd /opt/retailos
[[ -f .env ]] || { echo "/opt/retailos/.env is missing: run bootstrap.sh on the VM first." >&2; exit 1; }
previous="$(sed -n 's/^BACKEND_IMAGE=//p' .env.image 2>/dev/null || true)"
if [[ -n "$image" ]]; then
  printf 'BACKEND_IMAGE=%s\n' "$image" >.env.image
elif [[ -z "$previous" ]]; then
  echo "Nothing runs here yet: the first deploy needs --image." >&2
  exit 1
fi
compose() { docker compose --env-file .env --env-file .env.image "$@"; }

if ! compose up -d --wait --wait-timeout 180 --remove-orphans; then
  echo "Staging didn't turn healthy. The migration step's and the backend's last log lines:" >&2
  compose logs --tail 40 migrate >&2 || true
  compose logs --tail 80 backend >&2 || true
  if [[ -n "$previous" && "$previous" != "$image" ]]; then
    echo "Going back to $previous" >&2
    printf 'BACKEND_IMAGE=%s\n' "$previous" >.env.image
    compose up -d --wait --wait-timeout 180 || true
  fi
  exit 1
fi
compose ps
# Old images would fill the disk over time; the one running stays.
docker image prune -f >/dev/null
REMOTE

[[ "$url_check" == true ]] || exit 0
domain="$(remote sed -n 's/^STAGING_DOMAIN=//p' /opt/retailos/.env)"
url="https://api.${domain}/v3/api-docs/api"
echo "== Checking $url"
# The first deploy waits for Let's Encrypt to issue the certificates.
for _ in $(seq 1 30); do
  if curl -fsS -o /dev/null "$url"; then
    echo "Staging answers: $url"
    exit 0
  fi
  sleep 5
done
echo "Staging is running but $url doesn't answer. Check DNS for api.${domain} and the firewall." >&2
exit 1
