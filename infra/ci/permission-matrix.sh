#!/usr/bin/env bash
# Compares the permission matrix on ../Doc/security.html#rbac with
# shared/test-vectors/permission-matrix.json (AUTZ-08). Reads the sibling ../Doc checkout when
# there is one, else the page from POS-Doc's main branch, as endpoint-list.sh does.
set -euo pipefail
cd "$(dirname "$0")/../.."

page="../Doc/security.html"
if [[ ! -f "$page" ]]; then
  page="$(mktemp)"
  trap 'rm -f "$page"' EXIT
  curl --fail --silent --show-error --location --retry 3 --retry-all-errors \
    --output "$page" \
    https://raw.githubusercontent.com/devcity-contact/POS-Doc/main/security.html
fi
python=python3
python3 -c "" 2>/dev/null || python=python
"$python" -I infra/ci/permission-matrix.py "$page" shared/test-vectors/permission-matrix.json
