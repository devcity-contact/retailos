// Backend Gradle build (SET-02). See ../Doc/tech-stack.html for the approved libraries.

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    // Downloads the Java toolchain (JDK 25) when it isn't installed.
    // Settings plugins can't read the version catalog, so this version lives here.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    // Every repository is declared here; a project that adds its own fails the build.
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

buildCache {
    local {
        isEnabled = true
    }
    // A remote cache shared with CI is added with the CI pipeline (SET-10).
}

rootProject.name = "retailos-backend"
