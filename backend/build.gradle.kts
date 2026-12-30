plugins {
    java
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spotless)
}

group = "com.devcity.retailos"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        // JDK 25. Downloaded automatically if it isn't installed (see settings.gradle.kts).
        languageVersion = JavaLanguageVersion.of(libs.versions.java.get().toInt())
    }
}

// Every resolved configuration is pinned in gradle.lockfile, so a build never picks up a
// new transitive version by surprise. After changing a dependency or a version:
//   ./gradlew dependencies --write-locks
dependencyLocking {
    lockAllConfigurations()
    lockMode = LockMode.STRICT
}

// openapi-diff (CORE-11) runs on its own classpath: it uses swagger-parser with Jackson 2, which must
// not meet springdoc's swagger-core 3 on the application's classpath.
val openApiDiff: Configuration by configurations.creating

dependencies {
    // The Spring Boot and Spring Modulith BOMs manage the versions of everything without a version in the catalog.
    implementation(platform(libs.spring.boot.dependencies))
    implementation(platform(libs.spring.modulith.bom))

    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.jdbc)
    // Spring Data JPA / Hibernate for master data; JdbcClient for facts and reports (DB-12, tech-stack.html).
    implementation(libs.spring.boot.starter.data.jpa)
    // Argon2id password and PIN hashing (AUTN-01, tech-stack.html): Spring Security's encoder on Bouncy
    // Castle. Only the crypto library: the full starter would lock every endpoint before AUTN-05.
    implementation(libs.spring.security.crypto)
    // Every /api and /sync request checks its access token (AUTN-05, security.html#request-pipeline).
    implementation(libs.spring.boot.starter.oauth2.resource.server)
    implementation(libs.bouncycastle.prov)
    // Signing keys and the JWKS (AUTN-03), then access tokens (AUTN-04): Nimbus JOSE + JWT, the library
    // Spring Security's resource server uses (tech-stack.html). ES256 needs nothing else.
    implementation(libs.nimbus.jose.jwt)
    // Rate limits per IP and per user, in this process (AUTN-06, api.html#rate-limits).
    implementation(libs.bucket4j.core)
    implementation(libs.spring.boot.starter.validation)
    // E-mail over SMTP behind the MailSender port: Mailpit locally, a provider in production (AUTN-13).
    implementation(libs.spring.boot.starter.mail)
    // Liveness and readiness on the management port only, never on the public one (CORE-14).
    implementation(libs.spring.boot.starter.actuator)
    // Database migrations from src/main/resources/db/migration, run before the application starts (DB-01).
    implementation(libs.spring.boot.starter.flyway)
    runtimeOnly(libs.flyway.database.postgresql)
    implementation(libs.spring.modulith.api)
    // Domain events kept in the event_publication table until every listener has handled them
    // (CORE-12, ADR-007). Only the event modules, not the starter: it would also put the module
    // model and ArchUnit on the production classpath.
    implementation(libs.spring.modulith.events.core)
    runtimeOnly(libs.spring.modulith.events.jdbc)
    // Scheduled jobs run on one instance at a time, locked in PostgreSQL (CORE-13).
    implementation(libs.shedlock.spring)
    implementation(libs.shedlock.jdbc)
    // Unexpected errors (500s, failed jobs, ERROR log lines) to Sentry or GlitchTip, with personal
    // data removed first (OBS-01, operations.html#errors). Does nothing without SENTRY_DSN.
    implementation(libs.sentry.spring.boot.starter)
    implementation(libs.sentry.logback)
    // Tracing with OpenTelemetry (OBS-02, operations.html#tracing): a span for every request, which
    // continues the caller's traceparent; spans go out over OTLP only when an endpoint is set.
    implementation(libs.spring.boot.micrometer.tracing.opentelemetry)
    implementation(libs.micrometer.tracing.bridge.otel)
    implementation(libs.opentelemetry.exporter.otlp) {
        exclude(group = "io.opentelemetry", module = "opentelemetry-exporter-sender-okhttp")
    }
    runtimeOnly(libs.opentelemetry.exporter.sender.jdk)
    // OpenAPI document per API group, and Swagger UI in local and staging (CORE-10).
    implementation(libs.springdoc.openapi.webmvc.ui)
    // File storage on any S3-compatible service (CATL-07, tech-stack.html): the synchronous S3
    // client over Apache HttpClient; the asynchronous Netty client isn't used.
    implementation(platform(libs.aws.sdk.bom))
    implementation(libs.aws.s3) {
        exclude(group = "software.amazon.awssdk", module = "netty-nio-client")
    }
    // Compile-time too: the migration step sets the application role's password with PGConnection
    // (DEPL-03), which hashes it here, so the password itself never reaches the server's logs.
    implementation(libs.postgresql)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.modulith.core)
    testImplementation(libs.spring.modulith.docs)
    testImplementation(libs.archunit)
    testImplementation(libs.spring.boot.testcontainers)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)

    openApiDiff(libs.openapi.diff.cli)
    // Newer versions of what openapi-diff brings, so the dependency scan (SET-11) finds no known
    // vulnerabilities in it either. Only this tool's classpath: none of it reaches the application.
    // Targeted, not Spring Boot's BOM, which would also move its javax-era APIs to jakarta ones.
    openApiDiff(platform(libs.openapi.diff.jackson.bom))
    constraints {
        openApiDiff(libs.openapi.diff.logback.classic)
        openApiDiff(libs.openapi.diff.logback.core)
        openApiDiff(libs.openapi.diff.guava)
        openApiDiff(libs.openapi.diff.commons.configuration2)
        openApiDiff(libs.openapi.diff.rhino)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    // -parameters: Spring reads parameter names for binding and @PreAuthorize expressions.
    // -Xlint:all -Werror: every compiler warning fails the build (SET-09). Except "classfile": a
    // library's class files naming annotations that aren't on the classpath (Sentry's JetBrains
    // @ApiStatus, OBS-01) say nothing about this code.
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all,-classfile", "-Werror"))
}

// Formatting (SET-09): google-java-format for Java, plain whitespace rules for the other files.
// `./gradlew check` (and so `build`) fails on a badly formatted file; `./gradlew spotlessApply` fixes it.
spotless {
    java {
        target("src/*/java/**/*.java")
        googleJavaFormat(libs.versions.google.java.format.get()).reflowLongStrings()
        formatAnnotations()
        forbidWildcardImports()
    }
    format("misc") {
        target(
            "*.gradle.kts", "gradle/*.toml", "*.properties", "gradle/*.properties",
            "src/**/*.yml", "src/**/*.yaml", "src/**/*.properties", "src/**/*.sql", "src/**/*.factories",
        )
        trimTrailingWhitespace()
        leadingTabsToSpaces(4)
        endWithNewline()
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // Tests run with the test profile (application-test.yml); the database comes from Testcontainers.
    systemProperty("spring.profiles.active", "test")
    // The JSON cases shared with the TypeScript tests (e.g. rounding.json, CORE-01): a change there
    // must rerun the tests, not reuse a cached result.
    inputs.dir("../shared/test-vectors").withPropertyName("testVectors")
    // The demo data scripts (TEST-06): DemoDataIT loads them, so a change there reruns the tests.
    inputs.dir("../infra/seed").withPropertyName("demoData")
    // The committed OpenAPI documents (CORE-11): OpenApiDocumentsIT checks they are the ones the
    // application serves. With -PupdateOpenApi it writes them instead.
    inputs.dir("openapi").withPropertyName("openApiDocuments")
    systemProperty("retailos.openapi.update", providers.gradleProperty("updateOpenApi").isPresent)
}

// Only the executable jar: the container image (SET-12, Dockerfile) copies the single jar in build/libs.
tasks.jar {
    enabled = false
}

// ./gradlew bootRun uses the local profile unless SPRING_PROFILES_ACTIVE says otherwise.
tasks.bootRun {
    systemProperty("spring.profiles.active", providers.environmentVariable("SPRING_PROFILES_ACTIVE").getOrElse("local"))
}

// Module boundaries and architecture rules on their own (INV-03, INV-08, ADR-015): ./gradlew modulithVerify
// The same tests also run in `test`, so CI fails on a forbidden dependency either way.
tasks.register<Test>("modulithVerify") {
    description = "Checks the module boundaries and architecture rules, and writes the module docs to build/spring-modulith-docs."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter {
        includeTestsMatching("com.devcity.retailos.Modularity*")
        includeTestsMatching("com.devcity.retailos.Architecture*")
    }
}

// Breaking API changes (CORE-11, INV-13): compares two OpenAPI documents and fails when the new one
// would break a client built from the old one, e.g. a removed path or field, or a new required one.
// CI runs it for each group against the base branch (infra/ci/openapi-breaking.sh):
//   ./gradlew openApiDiff --args="--fail-on-incompatible <old.json> <new.json>"
tasks.register<JavaExec>("openApiDiff") {
    group = "verification"
    description = "Compares two OpenAPI documents (openapi-diff); pass them with --args."
    classpath = openApiDiff
    mainClass = "org.openapitools.openapidiff.cli.Main"
}
