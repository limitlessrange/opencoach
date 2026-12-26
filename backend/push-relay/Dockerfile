# The push relay (ADR 0050 §3). Build context: ./backend
#   docker build -f backend/push-relay/Dockerfile -t opencoach-push-relay backend
#
# The Apple key is NEVER baked into the image. Mount the .p8 file read-only and point RELAY_APNS_KEY_FILE at it; the key id, team id
# and topic come as RELAY_APNS_KEY_ID, RELAY_APNS_TEAM_ID and RELAY_APNS_TOPIC. Without all four the container stops at start
# with a line that names the missing one. Inside the container it binds 0.0.0.0; the compose file decides who can reach it.
#
# Where the runtime image takes the relay from: `build` (default: compile it here) or `prebuilt` (CI: the verify job already built and
# tested `push-relay.tar` with `assemble`; `--build-arg DIST_STAGE=prebuilt` unpacks ci-relay/push-relay.tar from the build context and
# skips the Gradle stage). Everything after it is the same.
ARG DIST_STAGE=build

# Base images by digest, and the runtime's packages brought up to date: see backend/Dockerfile.
FROM eclipse-temurin:25-jdk@sha256:a3004be8af9de358fb952d3535a3c3475d16d32430b9dff29f91a6fb8f9c8677 AS build
WORKDIR /workspace

# Gradle wrapper and build scripts first, so dependency resolution is cached until they change. Every project of
# settings.gradle.kts needs its directory, so all the others contribute their build scripts only.
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
COPY core/build.gradle.kts core/
COPY garmin-client/build.gradle.kts garmin-client/
COPY garmin-stub/build.gradle.kts garmin-stub/
COPY push-relay/build.gradle.kts push-relay/
COPY app/build.gradle.kts app/
# buildSrc is configured before any project: it needs its sources and the extractor it shares with garmin-client.
COPY buildSrc buildSrc
COPY garmin-client/src/buildTools garmin-client/src/buildTools
RUN chmod +x gradlew && ./gradlew --no-daemon --console=plain help -q

# The relay needs nothing of core, garmin-client or app.
COPY push-relay/src push-relay/src
RUN ./gradlew :push-relay:installDist --no-daemon --console=plain -x test

# The distribution tar has one top folder, push-relay/ (bin/, lib/), as installDist writes it.
FROM scratch AS prebuilt
ADD ci-relay/push-relay.tar /workspace/push-relay/build/install/

FROM ${DIST_STAGE} AS dist

FROM eclipse-temurin:25-jre@sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a AS runtime
RUN apt-get update && apt-get upgrade -y && rm -rf /var/lib/apt/lists/* /usr/bin/pebble
# No home directory and no shell: the relay writes nothing to disk.
RUN groupadd --system --gid 10001 relay \
    && useradd --system --uid 10001 --gid relay --no-create-home --home-dir /nonexistent --shell /usr/sbin/nologin relay
WORKDIR /app
# Root's and read-only to the relay's user.
COPY --from=dist --chmod=0555 /workspace/push-relay/build/install/push-relay /app
USER relay
ENV RELAY_BIND=0.0.0.0 \
    RELAY_PORT=8095 \
    JAVA_OPTS="-XX:MaxRAMPercentage=50"
EXPOSE 8095
ENTRYPOINT ["/app/bin/push-relay"]
