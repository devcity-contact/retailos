#!/usr/bin/env bash
# Checks that run on every change (SET-09, SET-10, WEB-01, WEB-07): Prettier over everything outside backend/,
# ESLint with the project's rules, tsc in every workspace package, and the tests that prove the ESLint
# rules and TypeScript settings still fire, and the unit and component tests (Vitest) of every package.
# Needs Node 24.11+ and the pnpm version pinned in package.json.
set -euo pipefail
cd "$(dirname "$0")/../.."
pnpm install --frozen-lockfile
pnpm check
