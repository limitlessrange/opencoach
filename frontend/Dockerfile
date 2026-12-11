# Multi-stage production build.
#
# Runtime proxying: /api/* is forwarded to the backend by the Route Handler in
# app/api/[...path]/route.ts, which reads BACKEND_URL on every request. We do
# not use next.config rewrites(): those are resolved at `next build`, so the
# URL would be baked into the image and ignore the container's environment.
#
#   docker build -t garmincoach-frontend .
#   docker run -p 3000:3000 -e BACKEND_URL=http://backend:8080 garmincoach-frontend

FROM node:24-alpine AS deps
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci

FROM node:24-alpine AS build
WORKDIR /app
ENV NEXT_TELEMETRY_DISABLED=1 \
    NEXT_OUTPUT=standalone
COPY --from=deps /app/node_modules ./node_modules
COPY . .
# ADR 0032: the feedback form sends the first 7 characters as the app version. Unset locally (the package version is used).
ARG BUILD_SHA=
ENV NEXT_PUBLIC_BUILD_SHA=$BUILD_SHA
RUN npm run build

FROM node:24-alpine AS runner
WORKDIR /app
ENV NODE_ENV=production \
    NEXT_TELEMETRY_DISABLED=1 \
    HOSTNAME=0.0.0.0 \
    PORT=3000 \
    BACKEND_URL=http://localhost:8080
RUN addgroup -S app && adduser -S app -G app
COPY --from=build --chown=app:app /app/.next/standalone ./
COPY --from=build --chown=app:app /app/.next/static ./.next/static
# The standalone output does not include public/: the service worker (sw.js, ADR 0031) lives there.
COPY --from=build --chown=app:app /app/public ./public
USER app
EXPOSE 3000
CMD ["node", "server.js"]
