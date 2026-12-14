#!/usr/bin/env bash
# Gets the Gradle User Home ready for CI to save it to the GitHub Actions cache (SET-10): stops the
# Gradle daemon of the given build, so no file is being written while the cache is packed, and removes
# the lock files a later run doesn't need (the recipe in actions/cache's Gradle example).
# Usage: infra/ci/gradle-cache-ready.sh <directory with gradlew>
set -euo pipefail
cd "$(dirname "$0")/../.."

project="${1:?Usage: infra/ci/gradle-cache-ready.sh <directory with gradlew>}"
(cd "$project" && ./gradlew --stop)
home="${GRADLE_USER_HOME:-$HOME/.gradle}"
rm -f "$home/caches/modules-2/modules-2.lock" "$home/caches/modules-2/gc.properties"
echo "Gradle User Home to cache: $(du -sh "$home/caches" | cut -f1) in caches/, $(du -sh "$home/wrapper" 2>/dev/null | cut -f1) in wrapper/"
