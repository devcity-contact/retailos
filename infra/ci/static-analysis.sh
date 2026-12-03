#!/usr/bin/env bash
# Static analysis (SET-11): Semgrep's open-source Java, TypeScript, JavaScript and React rules.
# High findings (ERROR, HIGH or CRITICAL) fail; the rest are listed (Doc: security.html#sdlc).
# A false positive: add `// nosemgrep: <rule-id>` with a reason on that line.
set -euo pipefail
source "$(dirname "$0")/lib.sh"
report="$(mktemp)"
trap 'rm -f "$report"' EXIT
status=0
run_in_repo "$SEMGREP_IMAGE" semgrep scan --metrics=off --json \
  --config p/java --config p/typescript --config p/javascript --config p/react >"$report" || status=$?
if [[ $status -ne 0 ]]; then
  # The gate prints the errors Semgrep put in its report; the scan itself still fails.
  "$(python_cmd)" "$(dirname "$0")/scan-gate.py" semgrep "$report" || true
  echo "::error::Semgrep failed (exit $status)."
  exit "$status"
fi
"$(python_cmd)" "$(dirname "$0")/scan-gate.py" semgrep "$report"
