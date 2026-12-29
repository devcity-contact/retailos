#!/usr/bin/env bash
# Builds the Android register as a debug APK (WEB-08), so Android never falls behind Windows: the
# register UI's build, copied into the Capacitor project, compiled by Gradle. It also builds the
# release APK, unsigned, and checks it is hardened (REGA-08, android-manifest.py): not debuggable, no
# cleartext, no backup, one exported component. Release signing (AAB for managed Google Play, signed
# APK for an MDM) comes with the release pipeline (../Doc/deployment.html).
# Needs Node 24.11+, the pinned pnpm, JDK 21 and the Android SDK (ANDROID_HOME); GitHub's Ubuntu
# runners have the SDK. The APK ends up in apps/register-android/android/app/build/outputs/apk/debug/.
set -euo pipefail
cd "$(dirname "$0")/../.."

if [[ -z "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}" ]]; then
  echo "::error::No Android SDK: set ANDROID_HOME (Android Studio installs one)."
  exit 1
fi

python3 -I infra/ci/android-manifest-test.py
pnpm install --frozen-lockfile
pnpm --filter register build
# Copies the build into the Android project and writes the generated Gradle files.
pnpm --filter register-android sync

init_script="$PWD/infra/ci/maven-central-mirror.init.gradle"
cd apps/register-android/android
# In CI, Maven Central comes through Google's mirror: Maven Central rate-limits shared runners (429).
mirror=()
if [[ -n "${CI:-}" ]]; then
  mirror=(--init-script "$init_script")
fi
./gradlew --no-daemon "${mirror[@]}" assembleDebug assembleRelease
python3 -I ../../../infra/ci/android-manifest.py .

apk=app/build/outputs/apk/debug/app-debug.apk
echo "Debug APK: apps/register-android/android/$apk ($(du -h "$apk" | cut -f1))"
