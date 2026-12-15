#!/usr/bin/env bash
# Endpoint list check (CORE-15): the committed OpenAPI documents against the endpoint list behind
# ../Doc/endpoints.html. Reads the list from the sibling ../Doc checkout when there is one (a local run),
# otherwise from the POS-Doc repository's main branch. See endpoint-list.py for the rules.
# Usage: infra/ci/endpoint-list.sh
set -euo pipefail
cd "$(dirname "$0")/../.."

list="../Doc/tools/build_endpoints.py"
if [[ ! -f "$list" ]]; then
  list="$(mktemp)"
  trap 'rm -f "$list"' EXIT
  curl --fail --silent --show-error --location --retry 3 --retry-all-errors \
    --output "$list" \
    https://raw.githubusercontent.com/devcity-contact/POS-Doc/main/tools/build_endpoints.py
fi
# python3 on Linux and macOS; Windows has only python. -I: the list is a downloaded file.
python=python3
python3 -c "" 2>/dev/null || python=python
"$python" -I infra/ci/endpoint-list.py "$list" backend/openapi
