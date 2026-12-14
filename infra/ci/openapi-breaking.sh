#!/usr/bin/env bash
# Breaking API changes (CORE-11, INV-13): each committed OpenAPI document (backend/openapi/<group>.json)
# is compared with the same file on the base commit, with openapi-diff. A removed path, operation or
# response field, a new required parameter or request field, or a changed type fails: a register or
# admin build from before the change would stop working. Additions pass.
# A change that must break the API needs a new version (/api/v2) next to the old one instead.
# Usage: infra/ci/openapi-breaking.sh <base-commit>. Needs JDK 25 (openapi-diff runs through Gradle,
# in backend/, so the new document is the relative path openapi/<group>.json).
set -euo pipefail
cd "$(dirname "$0")/../.."

base="${1:-}"
if [[ -z "$base" || "$base" =~ ^0+$ ]]; then
  echo "No base commit: nothing to compare."
  exit 0
fi
if ! git cat-file -e "${base}^{commit}" 2>/dev/null; then
  git fetch --quiet --no-tags --depth=1 origin "$base"
fi

# In CI, Maven Central comes through Google's mirror: Maven Central rate-limits shared runners (429).
mirror=()
if [[ -n "${CI:-}" ]]; then
  mirror=(--init-script "$PWD/infra/ci/maven-central-mirror.init.gradle")
fi

old="$(mktemp -d)"
trap 'rm -rf "$old"' EXIT
status=0
for document in backend/openapi/*.json; do
  group="$(basename "$document" .json)"
  if ! git show "$base:$document" >"$old/$group.json" 2>/dev/null; then
    echo "$group: new document, nothing to compare."
    continue
  fi
  echo "== $group: $document against $base"
  if ! (cd backend && ./gradlew --quiet "${mirror[@]}" openApiDiff \
    --args="--fail-on-incompatible $old/$group.json openapi/$group.json"); then
    echo "::error file=$document::$document breaks clients built from the base version (INV-13)." \
      "Keep the old path or field, or add a new API version."
    status=1
  fi
done
exit "$status"
