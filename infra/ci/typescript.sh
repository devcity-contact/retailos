#!/usr/bin/env bash
# Checks that run on every change (SET-09, SET-10): Prettier over everything outside backend/,
# ESLint with the project's rules, and the test that proves those rules still fire.
# Needs Node 22.13+ and the pnpm version pinned in package.json.
set -euo pipefail
cd "$(dirname "$0")/../.."
pnpm install --frozen-lockfile
pnpm check
