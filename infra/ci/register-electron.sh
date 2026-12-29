#!/usr/bin/env bash
# Starts the Windows register shell for real (REGA-01): the register UI's build inside the hardened
# Electron window, checked by Playwright for what the page can and can't reach
# (../Doc/security.html#register-security). Unit tests of the shell's rules run in typescript.sh.
# Needs Node 24.11+, the pinned pnpm and Windows (the shell's platform); CI runs it on windows-2025.
# Set electron_config_cache to keep Electron's download (about 160 MB) somewhere with room.
set -euo pipefail
cd "$(dirname "$0")/../.."

pnpm install --frozen-lockfile
# pnpm runs no install scripts, Electron's included: fetch its binary here (from the cache if there).
node apps/register-electron/node_modules/electron/install.js
pnpm --filter register build
pnpm --filter register-electron build

# The shell's CSP allows no inline scripts, so every <script> of the UI needs a src.
if grep -Eo '<script[^>]*>' apps/register/dist/index.html | grep -vq 'src='; then
  echo "::error::apps/register/dist/index.html has an inline <script>; the shell's CSP would block it."
  exit 1
fi
pnpm --filter register-electron e2e

echo "The Windows register shell started and passed its checks."
