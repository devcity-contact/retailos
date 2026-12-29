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
# infra/staging/ counts as backend: the image job tests the staging stack with the new image.
echo "backend=$(touches '^(backend/|shared/test-vectors/|infra/staging/)')"
# The admin app is built from its own folder, the shared packages, and the workspace's root files.
echo "admin=$(touches '^(apps/admin/|packages/|package\.json$|pnpm-lock\.yaml$|pnpm-workspace\.yaml$|tsconfig\.[a-z]+\.json$)')"
# The register (its UI, the Android shell, WEB-08, and the Windows shell, REGA-01) is built from its
# folders, the shared packages, and the workspace's root files.
echo "register=$(touches '^(apps/register/|apps/register-android/|apps/register-electron/|packages/|package\.json$|pnpm-lock\.yaml$|pnpm-workspace\.yaml$|tsconfig\.[a-z]+\.json$)')"
# The staging files themselves: the image job also tests deploy.sh (DEPL-02).
echo "staging=$(touches '^infra/staging/')"
