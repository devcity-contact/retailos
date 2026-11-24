# backend

Spring Boot 4 / Java 25 modular monolith (Spring Modulith), built with Gradle (Kotlin DSL).
Produces a Docker image pushed to GitHub Container Registry.

Package root: `com.devcity.retailos.<module>`. Every module is layered
`web/` → `service/` → `repository/`, with entities in `model/` (ADR-015).
Flyway migrations live in `src/main/resources/db/migration/`.

Next build-order tasks: SET-02 (Gradle build), SET-03 (application skeleton), SET-04 (the 15 modules).
