# ==============================================================================
# Opira Platform — Scraper Service Dockerfile (scraper-app)
# Host-prebuilt runtime image with minimal Alpine JRE and non-root execution.
# Pre-requisite on host: ./gradlew :scraper-app:installDist
# ==============================================================================

FROM eclipse-temurin:25-jre-alpine AS runtime

# Install wget, ca-certificates, and sed for healthchecks and launcher script normalization
RUN apk add --no-cache wget ca-certificates sed

# Create non-root system user and group (OWASP least-privilege)
RUN addgroup -g 10001 -S opira && \
    adduser -u 10001 -S opira -G opira -s /sbin/nologin

WORKDIR /app

# Copy application distribution pre-built on host
COPY scraper-app/build/install/scraper-app /app

# Ensure correct line endings, permissions, and log directory
RUN sed -i 's/\r$//' /app/bin/* && \
    chmod +x /app/bin/* && \
    mkdir -p /app/logs && \
    chown -R opira:opira /app

# Build provenance, recorded on each collection session.
# Pass via: docker compose build --build-arg or the BUILD_* variables read by docker-compose.yml.
ARG BUILD_GIT_SHA=unknown
ARG BUILD_GIT_DIRTY=unknown
ARG BUILD_TIME=unknown
ENV BUILD_GIT_SHA=$BUILD_GIT_SHA BUILD_GIT_DIRTY=$BUILD_GIT_DIRTY BUILD_TIME=$BUILD_TIME

USER opira

EXPOSE 8081

# Native container healthcheck using Ktor OpenAPI definition endpoint
HEALTHCHECK --interval=10s --timeout=5s --start-period=20s --retries=5 \
    CMD wget -qO- http://127.0.0.1:8081/api.json > /dev/null || exit 1

ENTRYPOINT ["/app/bin/scraper-app"]
