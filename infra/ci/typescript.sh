#!/usr/bin/env bash
# Checks that run on every change (SET-09, SET-10, WEB-01, WEB-07): Prettier over everything outside backend/,
# ESLint with the project's rules, tsc in every workspace package, and the tests that prove the ESLint
# rules and TypeScript settings still fire, and the unit and component tests (Vitest) of every package.
# First, that the generated API client is up to date (CORE-11).
# Needs Node 24.11+ and the pnpm version pinned in package.json.
set -euo pipefail
cd "$(dirname "$0")/../.."
pnpm install --frozen-lockfile
# CORE-11: the committed API client is the one generated from the committed OpenAPI documents.
pnpm --filter @retailos/api-client generate
if [[ -n "$(git status --porcelain -- packages/api-client/src/generated)" ]]; then
  git --no-pager diff -- packages/api-client/src/generated | head -n 60
  echo "::error::packages/api-client/src/generated is out of date with backend/openapi/." \
    "Run: pnpm --filter @retailos/api-client generate, and commit the result."
  exit 1
fi
pnpm check
