# backend

Spring Boot 4 / Java 25 modular monolith (Spring Modulith), built with Gradle (Kotlin DSL).
Produces a Docker image pushed to GitHub Container Registry.

Package root: `com.devcity.retailos.<module>`. Every module is layered
`web/` → `service/` → `repository/`, with entities in `model/` (ADR-015).
Flyway migrations live in `src/main/resources/db/migration/`.

## Build

Run from this folder (or add `-p backend` from the repository root):

```sh
./gradlew build          # compile, run the tests
./gradlew test           # tests only
./gradlew modulithVerify # module boundaries and architecture rules only, plus module docs
./gradlew spotlessApply  # format the code (google-java-format); `build` fails until it's formatted
```

`build` also fails on any compiler warning (`-Xlint:all -Werror`) and on wildcard imports.

The container image (`Dockerfile`) is built from the jar that `./gradlew bootJar` writes to `build/libs`.
CI builds, scans and smoke-tests it on every backend change and pushes it from `main`; see `../infra/ci/README.md`.

`modulithVerify` fails when a module uses another module's `internal` package or modules
depend on each other in a circle (INV-08), or when an architecture rule is broken: `double`
or `float` anywhere (INV-03), a controller calling a repository, HTTP types in a service,
classes in the wrong layer or with the wrong name, field or setter injection. The rules are in
`src/test/java/com/devcity/retailos/ArchitectureRules.java`. The same checks run in `test`. It also writes
module diagrams (PlantUML) and one AsciiDoc page per module to `build/spring-modulith-docs/`.

Integration tests (`*IT`) start a throwaway PostgreSQL 18 with Testcontainers, so
**Docker Desktop must be running** for `./gradlew test`.

## Run

```sh
./gradlew bootRun        # local profile: expects the local database from docker compose (SET-08)
```

Every run needs one environment profile, set with `SPRING_PROFILES_ACTIVE`. Without one the
application refuses to start.

| Profile | Used for | Database and secrets |
|---|---|---|
| `local` | your computer (`bootRun` picks it by default) | `localhost:5432/retailos`, user and password `retailos`; any value can be overridden with `DB_URL`, `DB_USER`, `DB_PASSWORD` |
| `test` | automated tests (set by Gradle) | Testcontainers starts a throwaway PostgreSQL 18 |
| `staging` | pre-release checks, pilot-shop training | only from environment variables |
| `prod` | real shops | only from environment variables |

Staging and production need these environment variables, from the host's secret store. If any is
missing the application stops at start-up and names them all:

| Variable | What it is |
|---|---|
| `DB_URL` | JDBC URL of the database, e.g. `jdbc:postgresql://db:5432/retailos` |
| `DB_USER`, `DB_PASSWORD` | the application's database login |
| `ADMIN_ORIGIN` | where the admin web app is served from, e.g. `https://admin.example.lk` |

RetailOS's own settings are typed and checked at start-up: `RetailOsProperties` (`retailos.*`)
in `platform/config`. Secrets never go in the `application*.yml` files; `SecretsInConfigTest`
fails if a password, secret, token or key is given a value or a default there.

## Toolchain

You don't need Gradle or JDK 25 installed, only some Java (8 or newer) to start the wrapper.
The wrapper downloads Gradle, and Gradle runs itself and the code on JDK 25, downloading it
the first time if it can't find one (`gradle/gradle-daemon-jvm.properties` and the toolchain
in `build.gradle.kts`). A JDK 25 in IntelliJ's `~/.jdks` folder is found automatically.

| File | What it does |
|---|---|
| `gradle/libs.versions.toml` | Every library and plugin version, in one place |
| `gradle.lockfile` | The exact version of every dependency, including transitive ones |
| `settings-gradle.lockfile` | The same for the settings script |
| `gradle/gradle-daemon-jvm.properties` | Makes Gradle itself run on JDK 25 |
| `gradle.properties` | Build cache, configuration cache, parallel builds |
| `gradle/wrapper/` | Pins the Gradle version (with its checksum) |

## Changing a dependency

1. Add or change it in `gradle/libs.versions.toml`, then use it in `build.gradle.kts`.
2. Refresh the lock file: `./gradlew dependencies --write-locks`.
3. Commit the catalog, the build file and `gradle.lockfile` together.

The build fails if a resolved version doesn't match the lock file, so nothing changes by surprise.
A new library must be on the approved list in `../Doc/tech-stack.html` first.
