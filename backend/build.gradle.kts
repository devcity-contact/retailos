plugins {
    java
    alias(libs.plugins.spring.boot)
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
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:deprecation,unchecked"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // Tests run with the test profile (application-test.yml); the database comes from Testcontainers.
    systemProperty("spring.profiles.active", "test")
}

// ./gradlew bootRun uses the local profile unless SPRING_PROFILES_ACTIVE says otherwise.
tasks.bootRun {
    systemProperty("spring.profiles.active", providers.environmentVariable("SPRING_PROFILES_ACTIVE").getOrElse("local"))
}

// Module boundaries and architecture rules on their own (INV-03, INV-08, ADR-015): ./gradlew modulithVerify
// The same tests also run in `test`, so CI fails on a forbidden dependency either way.
val modulithVerify by tasks.registering(Test::class) {
    description = "Checks the module boundaries and architecture rules, and writes the module docs to build/spring-modulith-docs."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter {
        includeTestsMatching("com.devcity.retailos.Modularity*")
        includeTestsMatching("com.devcity.retailos.Architecture*")
    }
}
