#!/usr/bin/env bash
# Builds the admin web app (WEB-02): the static files the CDN serves, and runs the browser tests on
# them (WEB-07). Lint, type checks and unit tests run in typescript.sh for every package; this script
# adds what only a build shows.
# Needs Node 24.11+ and the pnpm version pinned in package.json. Locally the browser tests need a
# browser: set PLAYWRIGHT_CHANNEL=msedge or chrome, or run `pnpm --filter admin exec playwright install chromium`.
set -euo pipefail
cd "$(dirname "$0")/../.."

pnpm install --frozen-lockfile
pnpm --filter admin build

# The router plugin regenerates the route tree during the build. A difference means a route was
# added or renamed without committing the new tree, so the type check ran against the old one.
if ! git diff --exit-code -- apps/admin/src/routeTree.gen.ts; then
  echo "::error::apps/admin/src/routeTree.gen.ts is out of date. Run 'pnpm --filter admin build' and commit it."
  exit 1
fi

# The admin site's CSP allows no inline scripts (../Doc/security.html), so every <script> needs a src.
if grep -Eo '<script[^>]*>' apps/admin/dist/index.html | grep -vq 'src='; then
  echo "::error::apps/admin/dist/index.html has an inline <script>; the CSP would block it."
  exit 1
fi
# Browser tests (Playwright) on the build: desktop and phone. CI downloads Playwright's Chromium.
if [[ -n "${CI:-}" ]]; then
  pnpm --filter admin exec playwright install --with-deps chromium
fi
pnpm --filter admin e2e

echo "Admin build is ready in apps/admin/dist/ and passed the browser tests."
