#!/usr/bin/env bash
# Deploy script test (DEPL-02): runs infra/staging/deploy.sh against a stand-in for the staging VM
# (Docker-in-Docker with an SSH server) with the backend image from image-build.sh, through a
# registry inside the stand-in so the image has a digest, as in GHCR. It checks that:
#   - a first deploy without --image is refused;
#   - a deploy starts the stack, and the API and the admin app answer through Caddy;
#   - an image that doesn't turn healthy is rolled back, and the API keeps answering;
#   - admin releases switch in one step and only the last 3 are kept;
#   - a deploy without --image keeps the image that runs;
#   - reset.sh (DEPL-04) refuses to go on unasked, then recreates the database with exactly the demo
#     shops, and the API answers again on the same image.
set -euo pipefail
source "$(dirname "$0")/lib.sh"

name="retailos-deploy-test-$$"
ssh_port=12222
https_port=19443
work="$(mktemp -d)"
cleanup() {
  docker rm -f "$name" >/dev/null 2>&1 || true
  rm -rf "$work"
}
fail() {
  echo "::error::Deploy test: $1"
  docker exec "$name" sh -c 'cd /opt/retailos && docker compose --env-file .env --env-file .env.image logs --tail 40' 2>&1 || true
  exit 1
}
trap cleanup EXIT
on_vm() { docker exec -i "$name" "$@"; }

echo "== Stand-in VM"
docker build -q -t retailos-deploy-test-vm - >/dev/null <<EOF
FROM $DIND_IMAGE
# What deploy.sh uses on the Ubuntu VM: SSH, bash and GNU coreutils (mv -T).
RUN apk add --no-cache openssh-server bash coreutils && ssh-keygen -A
EOF
# Privileged: Docker-in-Docker needs it. Only this throwaway container gets it.
docker run -d --privileged --name "$name" -e DOCKER_TLS_CERTDIR= \
  -p "127.0.0.1:$ssh_port:22" -p "127.0.0.1:$https_port:443" \
  --entrypoint sh retailos-deploy-test-vm -c '/usr/sbin/sshd && exec dockerd-entrypoint.sh' >/dev/null
for _ in $(seq 1 60); do on_vm docker info >/dev/null 2>&1 && break; sleep 1; done
on_vm docker info >/dev/null 2>&1 || fail "Docker didn't start in the stand-in VM."

ssh-keygen -q -t ed25519 -N "" -f "$work/key"
on_vm sh -c 'mkdir -p -m 700 /root/.ssh && cat >/root/.ssh/authorized_keys && chmod 600 /root/.ssh/authorized_keys' <"$work/key.pub"
on_vm sh -c 'mkdir -p /opt/retailos/admin && umask 077 && cat >/opt/retailos/.env' <<EOF
STAGING_DOMAIN=localhost
DB_MIGRATION_PASSWORD=$(openssl rand -hex 16)
DB_PASSWORD=$(openssl rand -hex 16)
JWT_SIGNING_KEY=$(openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 | openssl pkcs8 -topk8 -nocrypt -outform DER | openssl base64 -A)
MFA_ENCRYPTION_KEY=$(openssl rand -base64 32)
S3_SECRET_KEY=$(openssl rand -hex 32)
BACKEND_MEMORY=1g
EOF

echo "== Images with digests, from a registry in the stand-in"
on_vm docker run -d --name registry -p 5000:5000 "$REGISTRY_IMAGE" >/dev/null
docker save "$BACKEND_IMAGE" | on_vm docker load -q >/dev/null
on_vm docker tag "$BACKEND_IMAGE" localhost:5000/retailos-backend:good
# An image that exits at once: it never turns healthy.
printf 'FROM localhost:5000/retailos-backend:good\nENTRYPOINT ["java", "-version"]\n' |
  on_vm docker build -q -t localhost:5000/retailos-backend:broken - >/dev/null
for tag in good broken; do
  for _ in 1 2 3 4 5; do on_vm docker push -q "localhost:5000/retailos-backend:$tag" >/dev/null 2>&1 && break; sleep 2; done
done
# The registry's digest; Docker may also list the image's own id among RepoDigests.
digest() {
  local all
  all="$(on_vm docker image inspect "localhost:5000/retailos-backend:$1" \
    --format '{{range .RepoDigests}}{{println .}}{{end}}')"
  grep -m1 '^localhost:5000/' <<<"$all"
}
good="$(digest good)"
broken="$(digest broken)"
echo "good:   $good"
echo "broken: $broken"

# A throwaway container on this machine: its host key is new every run, so it isn't pinned here.
# The staging deploy in CI pins the real VM's key (STAGING_SSH_KNOWN_HOSTS).
key="$(host_path "$work/key")"
export DEPLOY_SSH_OPTIONS="-i $key -o Port=$ssh_port -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -o LogLevel=ERROR"
deploy() { bash "$REPO_ROOT/infra/staging/deploy.sh" root@127.0.0.1 --no-url-check "$@"; }
fetch() { curl -sk --resolve "$1:$https_port:127.0.0.1" "https://$1:$https_port$2"; }
running_image() { on_vm sed -n 's/^BACKEND_IMAGE=//p' /opt/retailos/.env.image; }
admin_build() {
  mkdir -p "$work/admin-$1"
  echo "<!doctype html><title>RetailOS admin</title><p>admin build $1</p>" >"$work/admin-$1/index.html"
  echo "$work/admin-$1"
}
api_answers() {
  for _ in $(seq 1 30); do
    grep -q '"RetailOS API"' <<<"$(fetch api.localhost /v3/api-docs/api)" && return 0
    sleep 2
  done
  return 1
}

echo "== A first deploy needs an image"
if deploy >"$work/out" 2>&1; then fail "a first deploy without --image went ahead."; fi
grep -q "first deploy needs --image" "$work/out" || fail "the refusal doesn't say why: $(cat "$work/out")"

echo "== Deploy the image and admin build 1"
deploy --image "$good" --admin "$(admin_build 1)" || fail "the deploy failed."
api_answers || fail "the API doesn't answer through Caddy after the deploy."
grep -q "admin build 1" <<<"$(fetch admin.localhost /settings)" || fail "the admin app isn't build 1."
[[ "$(running_image)" == "$good" ]] || fail ".env.image doesn't name the deployed image."

echo "== A broken image is rolled back"
if deploy --image "$broken" >"$work/out" 2>&1; then fail "the broken image counted as deployed."; fi
grep -q "Going back to $good" "$work/out" || fail "it didn't go back to the previous image: $(tail -20 "$work/out")"
[[ "$(running_image)" == "$good" ]] || fail ".env.image still names the broken image."
api_answers || fail "the API doesn't answer after the rollback."

echo "== Admin releases switch, and only 3 are kept"
for build in 2 3 4; do deploy --admin "$(admin_build "$build")" || fail "admin deploy $build failed."; done
grep -q "admin build 4" <<<"$(fetch admin.localhost /)" || fail "the admin app isn't the last build."
releases="$(on_vm sh -c 'ls -1 /opt/retailos/admin/releases | wc -l')"
[[ "$releases" -eq 3 ]] || fail "$releases admin releases kept instead of 3."
[[ "$(running_image)" == "$good" ]] || fail "an admin-only deploy changed the backend image."

echo "== Reset staging (DEPL-04)"
# Rows in the database as the owner, through psql in the stand-in's PostgreSQL container.
db() {
  on_vm sh -c 'cd /opt/retailos && docker compose --env-file .env --env-file .env.image exec -T postgres \
    psql --quiet --no-psqlrc -At -v ON_ERROR_STOP=1 -U retailos_migrator -d retailos'
}
db <<<"insert into tenant (name) values ('Left over from before the reset');" || fail "couldn't add a row to reset."
reset() { bash "$REPO_ROOT/infra/staging/reset.sh" root@127.0.0.1 "$@" </dev/null; }
if reset >"$work/out" 2>&1; then fail "reset.sh went ahead without --yes or a terminal."; fi
grep -q "add --yes" "$work/out" || fail "the refusal doesn't say why: $(cat "$work/out")"
[[ "$(db <<<"select count(*) from tenant where name like 'Left over%';")" == 1 ]] ||
  fail "the refused reset changed the database."
reset --yes || fail "the reset failed."
shops="$(db <<<"select string_agg(name, ' | ' order by name) from tenant;")"
[[ "$shops" == "City Pharmacy & Mart | Lanka Retail (Pvt) Ltd" ]] ||
  fail "after the reset the shops are '$shops', not exactly the two demo shops."
api_answers || fail "the API doesn't answer after the reset."
[[ "$(running_image)" == "$good" ]] || fail "the reset changed the backend image."

echo "Deploy test passed"
