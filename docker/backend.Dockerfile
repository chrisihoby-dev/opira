# syntax=docker/dockerfile:1
# ==============================================================================
# Opira Platform: backend images (book-api-app and scraper-app)
#
# One Dockerfile, two targets, one Gradle run: `docker compose build` builds the
# shared `builder` stage once and both runtime targets reuse it. Nothing is
# needed on the host but Docker (no JDK, no Gradle, no Android SDK).
#
#   docker build -f docker/backend.Dockerfile --target book-api    -t opira-book-api .
#   docker build -f docker/backend.Dockerfile --target scraper-app -t opira-scraper-app .
# ==============================================================================

# ── Stage 1: JDK 21 + Android SDK ─────────────────────────────────────────────
# Both backends depend on `:shared`, a Kotlin Multiplatform module that also has an
# Android target, so Gradle needs an Android SDK to configure the build even though
# no Android code is compiled here. This layer only changes when the pinned
# versions below change, so it is downloaded once and then served from the cache.
# Debian-based (glibc), not Alpine: the Android build tools do not run on musl.
FROM eclipse-temurin:21-jdk AS sdk

ARG CMDLINE_TOOLS_VERSION=16111833
ARG CMDLINE_TOOLS_SHA1=e025545c62a8e64c7559119566a569fb1dec5f60
ARG ANDROID_PLATFORM=platforms;android-37.0
ARG ANDROID_BUILD_TOOLS=build-tools;37.0.0

ENV ANDROID_HOME=/opt/android-sdk
ENV ANDROID_SDK_ROOT=/opt/android-sdk

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl unzip ca-certificates \
    && rm -rf /var/lib/apt/lists/*

RUN mkdir -p "$ANDROID_HOME/cmdline-tools" \
    && curl -fsSL -o /tmp/cmdline-tools.zip \
       "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_VERSION}_latest.zip" \
    && echo "${CMDLINE_TOOLS_SHA1}  /tmp/cmdline-tools.zip" | sha1sum -c - \
    && unzip -q /tmp/cmdline-tools.zip -d "$ANDROID_HOME/cmdline-tools" \
    && mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest" \
    && rm /tmp/cmdline-tools.zip

RUN yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --licenses > /dev/null \
    && "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" "${ANDROID_PLATFORM}" "${ANDROID_BUILD_TOOLS}"

# ── Stage 2: build both distributions with Gradle ─────────────────────────────
FROM sdk AS builder

WORKDIR /src
COPY . .

# - the Gradle home (wrapper, dependencies, build cache) is a BuildKit cache mount,
#   so a rebuild after a code change does not download anything again;
# - memory is capped so the build fits a default Docker Desktop VM;
# - `sed` keeps the build working when the repository was checked out with CRLF endings.
RUN --mount=type=cache,target=/root/.gradle \
    sed -i 's/\r$//' gradlew && chmod +x gradlew \
    && ./gradlew :book-api-app:installDist :scraper-app:installDist \
        --no-daemon --console=plain \
        "-Dorg.gradle.jvmargs=-Xmx3g -XX:MaxMetaspaceSize=768m -Dfile.encoding=UTF-8"

# ── Shared runtime base: slim JRE, non-root ───────────────────────────────────
FROM eclipse-temurin:21-jre-alpine AS runtime-base

# wget for the container healthchecks, ca-certificates for outbound TLS
RUN apk add --no-cache wget ca-certificates \
    && addgroup -g 10001 -S opira \
    && adduser -u 10001 -S opira -G opira -s /sbin/nologin

WORKDIR /app

# ── Target: book-api-app ──────────────────────────────────────────────────────
FROM runtime-base AS book-api

COPY --from=builder --chown=opira:opira /src/book-api-app/build/install/book-api-app /app
RUN mkdir -p /app/logs && chown opira:opira /app/logs

USER opira
EXPOSE 8083

HEALTHCHECK --interval=10s --timeout=5s --start-period=20s --retries=5 \
    CMD wget -qO- http://127.0.0.1:8083/api.json > /dev/null || exit 1

ENTRYPOINT ["/app/bin/book-api-app"]

# ── Target: scraper-app ───────────────────────────────────────────────────────
FROM runtime-base AS scraper-app

COPY --from=builder --chown=opira:opira /src/scraper-app/build/install/scraper-app /app
RUN mkdir -p /app/logs && chown opira:opira /app/logs

# Build provenance, recorded on each collection session (see docker-compose.yml).
ARG BUILD_GIT_SHA=unknown
ARG BUILD_GIT_DIRTY=unknown
ARG BUILD_TIME=unknown
ENV BUILD_GIT_SHA=$BUILD_GIT_SHA BUILD_GIT_DIRTY=$BUILD_GIT_DIRTY BUILD_TIME=$BUILD_TIME

USER opira
EXPOSE 8081

HEALTHCHECK --interval=10s --timeout=5s --start-period=20s --retries=5 \
    CMD wget -qO- http://127.0.0.1:8081/api.json > /dev/null || exit 1

ENTRYPOINT ["/app/bin/scraper-app"]
