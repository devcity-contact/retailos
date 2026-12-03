#!/usr/bin/env bash
# Secret scan (SET-11): gitleaks over the whole git history. Any finding fails (Doc: security.html#sdlc).
# A false positive: add `gitleaks:allow` in a comment on that line, or a rule to .gitleaks.toml.
# A real secret: rotate it first; removing it from the history doesn't make it safe again.
set -euo pipefail
source "$(dirname "$0")/lib.sh"
run_in_repo "$GITLEAKS_IMAGE" git --redact --no-banner --verbose --exit-code 1 /repo
