#!/usr/bin/env bash
# Builds the backend container image (SET-12) from the jar in backend/build/libs.
# Run `./gradlew bootJar` (or infra/ci/backend.sh) first. Tags the image $BACKEND_IMAGE.
# A release build (SET-13) sets VERSION, e.g. VERSION=1.4.0; it goes into the image's version label.
set -euo pipefail
source "$(dirname "$0")/lib.sh"
cd "$REPO_ROOT/backend"

shopt -s nullglob
jars=(build/libs/*.jar)
if [[ ${#jars[@]} -ne 1 ]]; then
  echo "::error::Expected exactly one jar in backend/build/libs, found ${#jars[@]}. Run ./gradlew bootJar first."
  exit 1
fi

docker build --build-arg "REVISION=$(git rev-parse HEAD)" --build-arg "VERSION=${VERSION:-dev}" -t "$BACKEND_IMAGE" .
docker image inspect "$BACKEND_IMAGE" --format 'Built {{index .RepoTags 0}}: {{.Size}} bytes, user {{.Config.User}}'
