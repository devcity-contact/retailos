#!/usr/bin/env bash
# Deploys a backend image to staging (DEPL-01, ../Doc/deployment.html#staging), from your computer
# now and from CI with DEPL-02. Needs SSH access as the deploy user that bootstrap.sh created.
#
#   infra/staging/deploy.sh retailos@<vm> ghcr.io/devcity-contact/retailos-backend@sha256:<digest>
#
# The image is named by digest, as the image push in CI writes it to the job summary, so staging
# runs exactly the image that passed. The script copies compose.yml and the Caddyfile to
# /opt/retailos, starts the new image and waits until every container is healthy. If the backend
# doesn't turn healthy it shows the backend's log and goes back to the image that ran before.
# Last, it checks from here that https://api.<domain> answers.
set -euo pipefail

target="${1:?usage: deploy.sh <user@vm> <image@sha256:digest>}"
image="${2:?usage: deploy.sh <user@vm> <image@sha256:digest>}"
[[ "$image" == *@sha256:* ]] ||
  { echo "Name the image by digest (...@sha256:...), not by tag, so staging runs exactly what CI built." >&2; exit 1; }

here="$(cd "$(dirname "$0")" && pwd)"
echo "== Copying compose.yml and Caddyfile to $target:/opt/retailos"
scp -q "$here/compose.yml" "$here/Caddyfile" "$target:/opt/retailos/"

echo "== Starting $image"
# shellcheck disable=SC2087 # the here-document runs on the VM, with the image as its argument
ssh "$target" bash -s -- "$image" <<'REMOTE'
set -euo pipefail
cd /opt/retailos
[[ -f .env ]] || { echo "/opt/retailos/.env is missing: run bootstrap.sh on the VM first." >&2; exit 1; }
compose() { docker compose --env-file .env --env-file .env.image "$@"; }

previous="$(sed -n 's/^BACKEND_IMAGE=//p' .env.image 2>/dev/null || true)"
printf 'BACKEND_IMAGE=%s\n' "$1" >.env.image
if ! compose up -d --wait --wait-timeout 180 --remove-orphans; then
  echo "Staging didn't turn healthy. The backend's last log lines:" >&2
  compose logs --tail 80 backend >&2 || true
  if [[ -n "$previous" && "$previous" != "$1" ]]; then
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

domain="$(ssh "$target" sed -n 's/^STAGING_DOMAIN=//p' /opt/retailos/.env)"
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
