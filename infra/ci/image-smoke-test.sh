#!/usr/bin/env bash
# Smoke test for the backend image (SET-12): starts it the way staging and production do
# (read-only root filesystem, writable /tmp only, no Linux capabilities, staging profile)
# against a throwaway PostgreSQL, and checks that it starts, serves HTTP, isn't running as root,
# turns healthy (CORE-14) and has no Actuator endpoint on the public port.
set -euo pipefail
source "$(dirname "$0")/lib.sh"

name="retailos-smoke-$$"
cleanup() {
  docker rm -f "$name-app" "$name-db" >/dev/null 2>&1 || true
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
for _ in $(seq 1 30); do
  docker exec "$name-db" pg_isready -U retailos -d retailos >/dev/null 2>&1 && break
  sleep 1
done
docker exec "$name-db" pg_isready -U retailos -d retailos >/dev/null || fail "PostgreSQL didn't start."

docker run -d --name "$name-app" --network "$name" -p 127.0.0.1::8080 \
  --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges \
  -e SPRING_PROFILES_ACTIVE=staging \
  -e DB_URL="jdbc:postgresql://$name-db:5432/retailos" -e DB_USER=retailos -e DB_PASSWORD=smoke-test \
  -e ADMIN_ORIGIN=https://admin.smoke-test.invalid \
  "$BACKEND_IMAGE" >/dev/null

started=false
for _ in $(seq 1 90); do
  if docker logs "$name-app" 2>&1 | grep -q "Started .* in "; then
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

code="$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$port/actuator/health" || true)"
[[ "$code" == 404 ]] || fail "Actuator answers on the public port ($code for /actuator/health)."
echo "No Actuator on the public port ($code for /actuator/health)"
echo "Image smoke test passed: $BACKEND_IMAGE"
