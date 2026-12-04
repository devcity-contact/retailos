#!/usr/bin/env bash
# Builds the admin web app (WEB-02): the static files the CDN serves. Lint and type checks run in
# typescript.sh for every package; this script adds what only a build shows.
# Needs Node 22.18+ (it runs TypeScript tests directly) and the pnpm version pinned in package.json.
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
echo "Admin build is ready in apps/admin/dist/."
