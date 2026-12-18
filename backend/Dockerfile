# Backend container image (SET-12). Doc: ../Doc/deployment.html#container
#
# Build the jar first, then the image (CI does the same: infra/ci/image-build.sh):
#   ./gradlew bootJar
#   docker build -t retailos-backend:local .
#
# Run it read-only, with a writable /tmp, as every environment does:
#   docker run --read-only --tmpfs /tmp -e SPRING_PROFILES_ACTIVE=staging -e DB_URL=... retailos-backend:local
#
# Base images are pinned by digest; Renovate proposes updates.

# Stage 1: split the Spring Boot jar into layers, so an image update that only changes our code
# reuses the dependency layers already on the host and in the registry.
FROM eclipse-temurin:25.0.5.1_2-jre-alpine-3.24@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89 AS layers
WORKDIR /layers
COPY build/libs/*.jar application.jar
RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

# Stage 2: the runtime image. A JRE only: no JDK, no build tools.
FROM eclipse-temurin:25.0.5.1_2-jre-alpine-3.24@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89

ARG REVISION=unknown
# The release version (SET-13), e.g. 1.4.0; "dev" for builds from main.
ARG VERSION=dev
LABEL org.opencontainers.image.title="retailos-backend" \
      org.opencontainers.image.description="RetailOS backend: Spring Boot modular monolith" \
      org.opencontainers.image.source="https://github.com/devcity-contact/retailos" \
      org.opencontainers.image.revision="${REVISION}" \
      org.opencontainers.image.version="${VERSION}"

# Security fixes Alpine published after the base image was built (Trivy lists them otherwise; NFR-08).
# A fixed numeric user, so platforms that require a non-root user can check it without a lookup.
RUN apk upgrade --no-cache \
    && addgroup -S -g 10001 app && adduser -S -D -H -u 10001 -G app app

WORKDIR /app
# Least-changing layers first. The files stay owned by root, so the app can't change its own code.
COPY --from=layers /layers/extracted/dependencies/ ./
COPY --from=layers /layers/extracted/spring-boot-loader/ ./
COPY --from=layers /layers/extracted/snapshot-dependencies/ ./
COPY --from=layers /layers/extracted/application/ ./

USER 10001:10001

# Error reports name the release they came from (OBS-01).
ENV RETAILOS_RELEASE="${VERSION}+${REVISION}"
# Heap follows the container's memory limit; the JVM exits on OutOfMemoryError so the platform restarts it.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+UseZGC -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
# Health checks answer on the management port 8081 (CORE-14). It is deliberately not EXPOSEd and
# never published: only this check and the platform's own probes, from inside, reach it.
# Readiness is DOWN while starting, stopping or without the database; busybox wget is in the base.
HEALTHCHECK --interval=10s --timeout=3s --start-period=90s --retries=3 \
    CMD wget -q -O /dev/null http://127.0.0.1:8081/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-jar", "application.jar"]
