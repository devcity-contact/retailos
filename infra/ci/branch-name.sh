#!/usr/bin/env bash
# Checks a branch name (SET-15): <type>/<module>/<ticket>-<short-name>, at most 60 characters.
# Usage: infra/ci/branch-name.sh <branch>, e.g. infra/ci/branch-name.sh feat/iam/AUTN-09-refresh-rotation
# CI runs it on every pull request; .githooks/pre-push runs it before a push. Rules and examples:
# ../Doc/branches.html#naming (the patterns below are the ones in ../Doc/branches.html#check).
set -euo pipefail

branch="${1:-}"
max_length=60

ticket='([A-Z][A-Z0-9]{0,4}-[0-9]{2}|GH-[0-9]+)'
short_name='[a-z0-9]+(-[a-z0-9]+){1,5}'
ticket_required="^(feat|fix|hotfix|refactor|perf)/[a-z0-9-]+/${ticket}-${short_name}\$"
ticket_optional="^(docs|test|chore|ci)/[a-z0-9-]+/(${ticket}-)?${short_name}\$"
release='^release/(backend|admin|register)-[0-9]+\.[0-9]+$'
# Renovate (renovate.json) names its own branches, e.g. renovate/patch.
bot='^renovate/'

fail() {
  echo "::error::Branch name '$branch': $1"
  echo "Format: <type>/<module>/<ticket>-<short-name>, e.g. feat/iam/AUTN-09-refresh-rotation,"
  echo "fix/sales/GH-142-receipt-gap or chore/deps/bump-spring-boot. See ../Doc/branches.html#naming."
  echo "To rename the current branch: git branch -m <new-name>"
  exit 1
}

if [[ -z "$branch" ]]; then
  fail "no branch name given."
fi
if [[ "$branch" == main ]]; then
  fail "main changes only through a pull request from a work branch."
fi
if ((${#branch} > max_length)); then
  fail "${#branch} characters, more than $max_length. Shorten the short name."
fi
if [[ "$branch" =~ $ticket_required || "$branch" =~ $ticket_optional ||
  "$branch" =~ $release || "$branch" =~ $bot ]]; then
  echo "Branch name '$branch' is fine."
  exit 0
fi

# Name the first part that is wrong, so the fix is obvious.
type="${branch%%/*}"
case "$type" in
  feat | fix | hotfix | refactor | perf | docs | test | chore | ci) ;;
  release) fail "a release branch is release/<app>-<major>.<minor>, e.g. release/register-1.6." ;;
  *) fail "'$type' isn't a type. Use feat, fix, hotfix, refactor, perf, test, docs, chore or ci." ;;
esac

IFS=/ read -r _ module rest <<<"$branch"
if [[ -z "$rest" || "$rest" == */* ]]; then
  fail "it needs exactly three parts separated by '/': type, module, then ticket and short name."
fi
if [[ ! "$module" =~ ^[a-z0-9-]+$ ]]; then
  fail "the module '$module' must be lowercase, e.g. iam, sales or repo."
fi
if [[ "$type" =~ ^(feat|fix|hotfix|refactor|perf)$ && ! "$rest" =~ ^${ticket}- ]]; then
  fail "a $type branch needs a ticket after the module: a task ID like AUTN-09 or GH-<issue>, in uppercase."
fi
fail "the short name (after the ticket, if any) must be 2 to 6 lowercase words joined by hyphens."
