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
```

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
DB_URL=jdbc:postgresql://localhost:5432/retailos DB_USER=retailos DB_PASSWORD=... ./gradlew bootRun
```

The database connection comes only from environment variables (`DB_URL`, `DB_USER`,
`DB_PASSWORD`). Requests are served on virtual threads. A local PostgreSQL in docker compose
arrives with SET-08.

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
