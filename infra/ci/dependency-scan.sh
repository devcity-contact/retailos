#!/usr/bin/env bash
# Dependency scan (SET-11): OSV-Scanner over every lockfile (backend/gradle.lockfile, pnpm-lock.yaml).
# Critical vulnerabilities (CVSS 9.0+) fail; the rest are listed, to fix within 14 days (NFR-08).
# To accept one for a while, add it to osv-scanner.toml with a reason and an ignoreUntil date.
set -euo pipefail
source "$(dirname "$0")/lib.sh"
report="$(mktemp)"
trap 'rm -f "$report"' EXIT
status=0
run_in_repo "$OSV_SCANNER_IMAGE" scan source --recursive --format json /repo >"$report" || status=$?
# 0: nothing found. 1: vulnerabilities found (the gate decides). Anything else: the scan itself failed.
if [[ $status -ne 0 && $status -ne 1 ]]; then
  echo "::error::OSV-Scanner failed (exit $status)."
  exit "$status"
fi
"$(python_cmd)" "$(dirname "$0")/scan-gate.py" osv "$report"
