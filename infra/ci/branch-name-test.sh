#!/usr/bin/env bash
# Tests branch-name.sh (SET-15) with the examples from ../Doc/branches.html#examples and the edge cases.
# Usage: infra/ci/branch-name-test.sh. CI runs it before checking the pull request's branch.
set -euo pipefail
cd "$(dirname "$0")"

good=(
  feat/iam/AUTN-09-refresh-rotation
  fix/sales/GH-142-receipt-gap
  feat/android/REGX-12-bluetooth-printer
  hotfix/sync/GH-201-duplicate-push
  chore/deps/bump-spring-boot
  docs/docs/branch-naming
  ci/repo/SET-15-branch-name-check
  feat/platform/SET-14-message-bundles
  refactor/core/CORE-03-split-cart-totals
  perf/reporting/REPT-04-daily-sales-index
  test/db/TEST-02-tenant-isolation
  release/register-1.6
  release/backend-1.12
  renovate/patch
  # Exactly 60 characters
  feat/purchasing/RECV-01-goods-received-note-with-batch-costs
)
bad=(
  ""
  main
  feature/login
  fix/GH-142
  feat/iam/autn-09-Refresh_Rotation
  dilan/test-stuff
  feat/iam/refresh-rotation
  feat/IAM/AUTN-09-refresh-rotation
  feat/iam/AUTN-9-refresh-rotation
  feat/iam/AUTN-09-rotation
  feat/iam/AUTN-09-one-two-three-four-five-six-seven
  feat/iam/AUTN-09-refresh_rotation
  feat/iam/AUTN-09-refresh-rotation/extra
  chore/deps/bump
  release/register-1.6.1
  release/pos-1.6
  # 61 characters
  feat/purchasing/RECV-01-goods-received-note-with-batch-costss
)

failures=0
for name in "${good[@]}"; do
  if ! out="$(bash branch-name.sh "$name" 2>&1)"; then
    echo "FAIL: '$name' should pass but didn't: $out"
    failures=$((failures + 1))
  fi
done
for name in "${bad[@]}"; do
  if out="$(bash branch-name.sh "$name" 2>&1)"; then
    echo "FAIL: '$name' should fail but passed"
    failures=$((failures + 1))
  else
    echo "ok: '$name' refused: $(head -n 1 <<<"$out")"
  fi
done

if ((failures > 0)); then
  echo "::error::$failures branch name test(s) failed."
  exit 1
fi
echo "All ${#good[@]} valid and ${#bad[@]} invalid branch names behave as expected."
