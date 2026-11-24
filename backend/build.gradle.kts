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
    implementation(libs.spring.modulith.api)
    runtimeOnly(libs.postgresql)

    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.modulith.core)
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
}
