#!/usr/bin/env bash
# Smoke test for the backend image (SET-12): starts it the way staging and production do
# (read-only root filesystem, writable /tmp only, no Linux capabilities, staging profile)
# against a throwaway PostgreSQL and file storage (SeaweedFS, CATL-07), after the migration step (DEPL-03) with the same image. It
# checks that the step ends by itself, and that the application starts as retailos_app, serves
# HTTP, isn't running as root, turns healthy (CORE-14) and has no Actuator on the public port.
set -euo pipefail
source "$(dirname "$0")/lib.sh"

name="retailos-smoke-$$"
cleanup() {
  docker rm -f "$name-migrate" "$name-app" "$name-db" "$name-s3" >/dev/null 2>&1 || true
  docker network rm "$name" >/dev/null 2>&1 || true
}
fail() {
  echo "::error::Image smoke test: $1"
  echo "--- application log ---"
  docker logs "$name-app" 2>&1 | tail -60 || true
  exit 1
}
trap cleanup EXIT

docker network create "$name" >/dev/null
docker run -d --name "$name-db" --network "$name" \
  -e POSTGRES_DB=retailos -e POSTGRES_USER=retailos -e POSTGRES_PASSWORD=smoke-test \
  "$POSTGRES_IMAGE" >/dev/null
# Over TCP: on its first start the image runs a temporary server that listens only on the Unix
# socket while it creates the database, then stops it and starts the real one. Asking over the
# socket could catch the temporary server just before it stops.
for _ in $(seq 1 30); do
  docker exec "$name-db" pg_isready -h 127.0.0.1 -U retailos -d retailos >/dev/null 2>&1 && break
  sleep 1
done
if ! docker exec "$name-db" pg_isready -h 127.0.0.1 -U retailos -d retailos >/dev/null; then
  echo "--- database container ---"
  docker inspect --format '{{.State.Status}} exit={{.State.ExitCode}} oom={{.State.OOMKilled}} {{.State.Error}}' "$name-db" || true
  docker logs "$name-db" 2>&1 | tail -40 || true
  fail "PostgreSQL didn't start."
fi

# File storage (CATL-07): readiness asks for the bucket, so the application turns healthy only
# with storage that answers. A throwaway key; the bucket is made once the S3 API is up.
s3_secret="$(openssl rand -hex 32)"
s3_config="$(printf '{"identities":[{"name":"smoke","credentials":[{"accessKey":"smoke","secretKey":"%s"}],"actions":["Admin","Read","Write","List"]}]}' "$s3_secret")"
MSYS_NO_PATHCONV=1 docker run -d --name "$name-s3" --network "$name" -e S3_CONFIG="$s3_config" \
  --entrypoint /bin/sh "$SEAWEEDFS_IMAGE" -c \
  'printf %s "$S3_CONFIG" >/tmp/s3.json && exec weed server -dir=/data -ip.bind=0.0.0.0 -s3 -s3.port=8333 -s3.config=/tmp/s3.json' >/dev/null
bucket=false
for _ in $(seq 1 60); do
  buckets="$(docker exec "$name-s3" sh -c 'echo "s3.bucket.create -name retailos-smoke" | weed shell -master=127.0.0.1:9333 >/dev/null 2>&1; echo "s3.bucket.list" | weed shell -master=127.0.0.1:9333 2>/dev/null' || true)"
  if grep -qw retailos-smoke <<<"$buckets"; then
    bucket=true
    break
  fi
  sleep 1
done
[[ $bucket == true ]] || { docker logs "$name-s3" 2>&1 | tail -40; fail "the file storage didn't start."; }
storage=(-e S3_BUCKET=retailos-smoke -e S3_ENDPOINT="http://$name-s3:8333" -e S3_ACCESS_KEY=smoke -e S3_SECRET_KEY="$s3_secret")
echo "File storage is up with its bucket"

# The migration step first (DEPL-03): the same image as the owner applies the migrations, gives
# retailos_app its login, and must end by itself, successfully.
app_password="smoke-app-$$"
# A throwaway token signing key: staging requires one (AUTN-03).
signing_key="$(openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 | openssl pkcs8 -topk8 -nocrypt -outform DER | openssl base64 -A)"
mfa_key="$(openssl rand -base64 32)"
migrate_log="$(mktemp)"
# MSYS_NO_PATHCONV: Git Bash must not rewrite /tmp (lib.sh does the same for its docker wrapper).
if ! MSYS_NO_PATHCONV=1 timeout 120 docker run --rm --name "$name-migrate" --network "$name" \
  --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges \
  -e SPRING_PROFILES_ACTIVE=staging,migrate \
  -e DB_URL="jdbc:postgresql://$name-db:5432/retailos" \
  -e DB_MIGRATION_USER=retailos -e DB_MIGRATION_PASSWORD=smoke-test \
  -e DB_USER=retailos_app -e DB_PASSWORD="$app_password" \
  -e ADMIN_ORIGIN=https://admin.smoke-test.invalid -e JWT_SIGNING_KEY="$signing_key" -e MFA_ENCRYPTION_KEY="$mfa_key" -e MAIL_PASSWORD= \
  "${storage[@]}" "$BACKEND_IMAGE" >"$migrate_log" 2>&1; then
  tail -40 "$migrate_log"
  fail "the migration step didn't end successfully within 120 seconds."
fi
grep -q "The migration step is done" "$migrate_log" || { tail -40 "$migrate_log"; fail "the migration step ended without finishing."; }
rm -f "$migrate_log"
echo "Migration step applied the migrations and ended"

# Then the application, as retailos_app, which can't change the schema (DB-02).
docker run -d --name "$name-app" --network "$name" -p 127.0.0.1::8080 \
  --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges \
  -e SPRING_PROFILES_ACTIVE=staging \
  -e DB_URL="jdbc:postgresql://$name-db:5432/retailos" -e DB_USER=retailos_app -e DB_PASSWORD="$app_password" \
  -e ADMIN_ORIGIN=https://admin.smoke-test.invalid -e JWT_SIGNING_KEY="$signing_key" -e MFA_ENCRYPTION_KEY="$mfa_key" -e MAIL_PASSWORD= \
  "${storage[@]}" "$BACKEND_IMAGE" >/dev/null

started=false
for _ in $(seq 1 90); do
  if grep -q "Started .* in " <<<"$(docker logs "$name-app" 2>&1)"; then
    started=true
    break
  fi
  [[ "$(docker inspect -f '{{.State.Running}}' "$name-app")" == true ]] || fail "the application exited during start-up."
  sleep 1
done
[[ $started == true ]] || fail "the application didn't start within 90 seconds."
echo "Started: $(docker logs "$name-app" 2>&1 | grep -o "Started .* in [0-9.]* seconds.*" | head -1)"

uid="$(docker exec "$name-app" id -u)"
[[ "$uid" != 0 ]] || fail "the application runs as root."
echo "Runs as user id $uid"

port="$(docker port "$name-app" 8080/tcp | head -1 | sed 's/.*://')"
code="$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$port/" || true)"
[[ "$code" != 000 ]] || fail "nothing answers on port 8080."
echo "HTTP on port 8080 answers ($code for /)"

# The image's HEALTHCHECK asks readiness on the management port (CORE-14).
health=""
for _ in $(seq 1 60); do
  health="$(docker inspect -f '{{.State.Health.Status}}' "$name-app")"
  [[ "$health" == healthy ]] && break
  sleep 1
done
[[ "$health" == healthy ]] || fail "the container's health check isn't healthy ($health)."
echo "Health check: $health"

# The JWKS (AUTN-03) publishes exactly the key it was given, and only its public half.
jwks="$(curl -s "http://127.0.0.1:$port/api/v1/.well-known/jwks.json" || true)"
grep -Eq '"kty" *: *"EC"' <<<"$jwks" && grep -Eq '"alg" *: *"ES256"' <<<"$jwks" || fail "the JWKS doesn't publish the signing key: $jwks"
! grep -q '"d"' <<<"$jwks" || fail "the JWKS shows a private key."
[[ "$(grep -o '"kid"' <<<"$jwks" | wc -l)" == 1 ]] || fail "the JWKS should have one key here: $jwks"
echo "JWKS publishes the signing key's public half"

code="$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$port/actuator/health" || true)"
[[ "$code" == 404 ]] || fail "Actuator answers on the public port ($code for /actuator/health)."
echo "No Actuator on the public port ($code for /actuator/health)"
echo "Image smoke test passed: $BACKEND_IMAGE"
