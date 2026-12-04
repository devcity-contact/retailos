# apps/register-android

The Android shell for the register (WEB-08): a Capacitor 8 project that wraps `apps/register`'s
build into an Android app, `com.devcity.retailos.register`, for Android 10 and later (`minSdk` 29).
Every pull request that touches the register or the shared packages builds a debug APK in CI (the
**Android** job; the APK is a build artifact for 7 days).

| Path                       | What it holds                                                            |
| -------------------------- | ------------------------------------------------------------------------ |
| `capacitor.config.ts`      | App ID and name, where the web build is (`../register/dist`), https only |
| `android/`                 | The Gradle project (Android Gradle Plugin 8.13, Gradle 8.14, Java 21)    |
| `android/variables.gradle` | SDK levels and AndroidX versions                                         |

## Build a debug APK

Needs JDK 21 and the Android SDK (Android Studio installs it; set `ANDROID_HOME`):

```bash
bash infra/ci/android.sh
# or step by step:
pnpm --filter register build
pnpm --filter register-android sync      # copies the build in, writes the generated Gradle files
cd apps/register-android/android && ./gradlew assembleDebug
```

`pnpm --filter register-android sync` must run before Gradle or Android Studio: it writes
`capacitor.settings.gradle`, `app/capacitor.build.gradle` and the web assets, which aren't committed.

Still to come: release hardening (no WebView debugging, minimal exported components, REGA-08), the
encrypted database (REGA-09), the `retailos-device` printer plugin (REGX-12), camera scanning
(REGC-09), and signed release builds (deployment).
