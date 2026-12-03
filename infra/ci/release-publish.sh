#!/usr/bin/env bash
# Creates the GitHub Release for a release tag (SET-13). The notes list the Conventional Commit
# subjects that changed this app since its previous tag, and name the image by digest.
# Usage: infra/ci/release-publish.sh <tag> <image digest>
#   RELEASE_DRY_RUN=1 prints the title and notes instead of creating the release.
# Needs the full history and tags (checkout with fetch-depth: 0) and GH_TOKEN with contents: write.
set -euo pipefail

tag="$1"
image="$2"
app="${tag%%-v*}"
version="${tag#"$app"-v}"

# The folders each app is built from; commits outside them don't belong in its notes.
case "$app" in
  backend) paths=(backend shared/test-vectors) ;;
  *)
    echo "::error::No release notes paths for $app yet."
    exit 1
    ;;
esac

previous="$(git describe --tags --abbrev=0 --match "$app-v*" "$tag^" 2>/dev/null || true)"
notes="$(mktemp)"
trap 'rm -f "$notes"' EXIT
{
  echo "Image: \`$image\`"
  echo
  echo "Deploy by this digest. Database migrations run before the new version starts."
  echo
  echo "## Changes${previous:+ since $previous}"
  echo
  changes="$(git log --no-merges --format='- %s (%h)' "${previous:+$previous..}$tag" -- "${paths[@]}")"
  echo "${changes:-- No changes to the $app since $previous.}"
} >"$notes"

title="${app^} $version"
if [[ "${RELEASE_DRY_RUN:-}" == 1 ]]; then
  echo "$title"
  cat "$notes"
  exit 0
fi
gh release create "$tag" --verify-tag --title "$title" --notes-file "$notes"
