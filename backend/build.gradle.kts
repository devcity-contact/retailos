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

dependencies {
    // The Spring Boot and Spring Modulith BOMs manage the versions of everything without a version in the catalog.
    implementation(platform(libs.spring.boot.dependencies))
    implementation(platform(libs.spring.modulith.bom))

    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.jdbc)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.modulith.api)
    // OpenAPI document per API group, and Swagger UI in local and staging (CORE-10).
    implementation(libs.springdoc.openapi.webmvc.ui)
    runtimeOnly(libs.postgresql)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.modulith.core)
    testImplementation(libs.spring.modulith.docs)
    testImplementation(libs.archunit)
    testImplementation(libs.spring.boot.testcontainers)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    // -parameters: Spring reads parameter names for binding and @PreAuthorize expressions.
    // -Xlint:all -Werror: every compiler warning fails the build (SET-09).
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all", "-Werror"))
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
