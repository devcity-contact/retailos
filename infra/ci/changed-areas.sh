#!/usr/bin/env bash
# Decides which parts of the repository a change touches, so CI builds only those (SET-10).
# Usage: infra/ci/changed-areas.sh <base-commit> [<head-commit>]
# Prints one "area=true|false" line per area, ready to append to $GITHUB_OUTPUT.
# Everything runs when the base is unknown (first push of a branch, shallow history)
# or when the CI itself changes.
set -euo pipefail

base="${1:-}"
head="${2:-HEAD}"

all=false
if [[ -z "$base" || "$base" =~ ^0+$ ]]; then
  all=true
elif ! git cat-file -e "${base}^{commit}" 2>/dev/null &&
  ! git fetch --quiet --no-tags --depth=1 origin "$base" 2>/dev/null; then
  all=true
fi

files=""
if [[ "$all" == false ]]; then
  files="$(git diff --name-only "$base" "$head")"
  if grep -qE '^(\.github/workflows/|infra/ci/)' <<<"$files"; then
    all=true
  fi
fi

# touches <regex>: true when any changed file matches, or when everything runs.
touches() {
  if [[ "$all" == true ]] || grep -qE "$1" <<<"$files"; then echo true; else echo false; fi
}

# Shared test vectors are read by the Java tests too.
echo "backend=$(touches '^(backend/|shared/test-vectors/)')"
# Areas for apps/admin, apps/register* and packages/ are added with their first build (WEB tasks).
