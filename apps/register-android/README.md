# apps/register-android

The Android shell for the register (WEB-08): a Capacitor 9 project that wraps `apps/register`'s
build into an Android app, `com.devcity.retailos.register`, for Android 10 and later (`minSdk` 29).
Every pull request that touches the register or the shared packages builds a debug APK in CI (the
**Android** job; the APK is a build artifact for 7 days).

| Path                       | What it holds                                                            |
| -------------------------- | ------------------------------------------------------------------------ |
| `capacitor.config.ts`      | App ID and name, where the web build is (`../register/dist`), https only |
| `android/`                 | The Gradle project (Android Gradle Plugin 9.4, Gradle 9.8, Java 21)      |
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

## Release hardening (REGA-08)

| Rule                                   | Where                                                                    |
| -------------------------------------- | ------------------------------------------------------------------------ |
| WebView debugging only in debug builds | `MainActivity.java` (and `webContentsDebuggingEnabled: false` in config) |
| HTTPS only, system CAs only            | `usesCleartextTraffic`, `res/xml/network_security_config.xml`            |
| No backup or device-to-device copy     | `allowBackup`, `res/xml/data_extraction_rules.xml`                       |
| One exported component, the launcher   | `AndroidManifest.xml` (no FileProvider, AndroidX's profile receiver off) |

CI builds the unsigned release APK too, and `infra/ci/android-manifest.py` checks its merged
manifest, the network config and the packaged Capacitor config for each rule.

## The encrypted database (REGA-09)

`@capacitor-community/sqlite` (SQLCipher) opens `registerSQLite.db` at start, from
`apps/register/src/android/`. Its passphrase is made once and kept by the plugin under the Android
Keystore. The schema and migrations are `@retailos/register-core`'s, the same as Windows.

Still to come: the rest of the bridge on Android (enrollment, sign-in, sync), the `retailos-device` printer plugin (REGX-12), camera scanning
(REGC-09), and signed release builds (deployment).
