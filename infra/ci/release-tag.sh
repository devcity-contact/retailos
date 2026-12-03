#!/usr/bin/env bash
# Checks a release tag (SET-13) and prints "app=" and "version=" lines for $GITHUB_OUTPUT.
# Usage: infra/ci/release-tag.sh <tag>, e.g. infra/ci/release-tag.sh backend-v1.4.0
# Each app has its own tag and semantic version (../Doc/repository.html#releases), and a release is
# always built from a commit that is already on main.
set -euo pipefail

tag="$1"
pattern='^(backend|admin|register)-v(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$'
if [[ ! "$tag" =~ $pattern ]]; then
  echo "::error::Release tag '$tag' must look like backend-v1.4.0, admin-v1.3.0 or register-v1.6.0."
  exit 1
fi
app="${BASH_REMATCH[1]}"
version="${tag#"$app"-v}"

if ! git merge-base --is-ancestor "$tag^{commit}" origin/main; then
  echo "::error::$tag points to a commit that isn't on main. Tag a commit on main whose CI result passed."
  exit 1
fi

if [[ "$app" != backend ]]; then
  echo "::error::There is no release build for $app yet. It is added with the $app app (see OPS-01 and REGR-01)."
  exit 1
fi

echo "app=$app"
echo "version=$version"
