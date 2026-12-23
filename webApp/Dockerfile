# ==============================================================================
# Opira Platform — Web Application Dockerfile (webApp)
# Multi-stage build: Angular 22 compile ➔ Hardened Nginx Alpine runtime.
# ==============================================================================

# ── Stage 1: Angular Build ─────────────────────────────────────────────────────
FROM node:26-alpine AS builder

WORKDIR /app

# Cache dependencies
COPY package.json package-lock.json .npmrc ./
RUN npm ci --ignore-scripts --legacy-peer-deps

# Copy Angular project configuration and source trees
COPY angular.json tsconfig.json tsconfig.app.json tsconfig.spec.json ./
COPY public ./public
COPY src ./src

# Compile production bundle (outputs to dist/book-ui/browser)
RUN npm run build

# ── Stage 2: Hardened Nginx Static Server ──────────────────────────────────────
FROM nginx:1.31-alpine AS runtime

# Remove default Nginx welcome page
RUN rm -rf /usr/share/nginx/html/*

# Copy built SPA bundle into Nginx root
COPY --from=builder /app/dist/book-ui/browser /usr/share/nginx/html

# Copy custom Nginx configuration with SPA routing and API reverse proxy
# It is a template: at start, the nginx image writes it to conf.d with this one variable filled in (nginx's own
# $variables are left alone).
ENV ACCOUNT_RATE_LIMIT_PER_MINUTE=20 \
    NGINX_ENVSUBST_FILTER=^ACCOUNT_RATE_LIMIT_PER_MINUTE$
RUN rm /etc/nginx/conf.d/default.conf
COPY nginx.conf /etc/nginx/templates/default.conf.template

# Writes /config.json from the container's environment at start (anon key, optional addresses): see the script.
COPY docker-entrypoint.d/40-runtime-config.sh /docker-entrypoint.d/40-runtime-config.sh
RUN chmod +x /docker-entrypoint.d/40-runtime-config.sh

EXPOSE 80

# Define native healthcheck verifying static index.html serving
HEALTHCHECK --interval=10s --timeout=5s --start-period=10s --retries=5 \
    CMD wget -qO- http://127.0.0.1:80/index.html > /dev/null || exit 1

CMD ["nginx", "-g", "daemon off;"]
