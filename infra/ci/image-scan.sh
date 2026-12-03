#!/usr/bin/env bash
# Scans the backend image with Trivy (SET-12). Doc: security.html#sdlc
# - Vulnerabilities in the image's OS packages and Java libraries: CRITICAL fails, the rest are listed.
# - Dockerfile misconfigurations: HIGH and CRITICAL fail, the rest are listed.
# To accept a vulnerability for a while, add its ID to .trivyignore with a comment and an `exp:` date.
set -euo pipefail
source "$(dirname "$0")/lib.sh"

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
# Trivy reads the image from a saved tar, so it never needs access to the Docker socket.
docker save "$BACKEND_IMAGE" -o "$(host_path "$work")/image.tar"
# Trivy's vulnerability databases are kept in a Docker volume between runs.
EXTRA_DOCKER_ARGS=(-v "$(host_path "$work"):/scan" -v retailos-trivy-cache:/root/.cache/trivy)

status=0
run_in_repo "$TRIVY_IMAGE" image --input /scan/image.tar --scanners vuln \
  --format json --output /scan/vulnerabilities.json --quiet || status=$?
[[ $status -eq 0 ]] || { echo "::error::Trivy image scan failed (exit $status)."; exit "$status"; }
run_in_repo "$TRIVY_IMAGE" config --format json --output /scan/dockerfile.json --quiet backend/Dockerfile || status=$?
[[ $status -eq 0 ]] || { echo "::error::Trivy Dockerfile scan failed (exit $status)."; exit "$status"; }

gate=0
"$(python_cmd)" "$(dirname "$0")/scan-gate.py" trivy "$work/vulnerabilities.json" || gate=1
"$(python_cmd)" "$(dirname "$0")/scan-gate.py" trivy "$work/dockerfile.json" || gate=1
exit "$gate"
