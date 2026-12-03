#!/usr/bin/env bash
# Pushes the scanned and smoke-tested backend image (SET-12) to the container registry.
# Usage: infra/ci/image-push.sh <repository> <tag>...
#   e.g. infra/ci/image-push.sh ghcr.io/devcity-contact/retailos-backend main sha-0123456789ab
# Log in to the registry first (CI uses the workflow's token).
set -euo pipefail
source "$(dirname "$0")/lib.sh"

repository="$1"
shift
for tag in "$@"; do
  docker tag "$BACKEND_IMAGE" "$repository:$tag"
  docker push --quiet "$repository:$tag"
done
digest="$(docker image inspect "$repository:$1" --format '{{index .RepoDigests 0}}')"
echo "Pushed $digest (tags: $*)"
echo "Deploy by digest, not by tag: $digest" >>"${GITHUB_STEP_SUMMARY:-/dev/null}"
# For the release step (SET-13), which names the digest in the GitHub Release.
echo "digest=$digest" >>"${GITHUB_OUTPUT:-/dev/null}"
