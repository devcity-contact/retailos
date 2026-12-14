#!/usr/bin/env bash
# Backend checks (SET-10): formatting (Spotless), compile with -Werror, unit and Testcontainers
# integration tests, module boundaries and ArchUnit rules. Needs JDK 25 and Docker.
set -euo pipefail
cd "$(dirname "$0")/../../backend"
# In CI, Maven Central comes through Google's mirror: Maven Central rate-limits shared runners (429).
mirror=()
if [[ -n "${CI:-}" ]]; then
  mirror=(--init-script "$PWD/../infra/ci/maven-central-mirror.init.gradle")
fi
./gradlew --stacktrace "${mirror[@]}" build modulithVerify
