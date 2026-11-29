#!/usr/bin/env bash
# Backend checks (SET-10): formatting (Spotless), compile with -Werror, unit and Testcontainers
# integration tests, module boundaries and ArchUnit rules. Needs JDK 25 and Docker.
set -euo pipefail
cd "$(dirname "$0")/../../backend"
./gradlew --stacktrace build modulithVerify
