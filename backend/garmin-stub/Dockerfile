# The synthetic Garmin Personal API (ADR 0006). Build context: ./backend
#   docker build -f backend/garmin-stub/Dockerfile -t garmincoach-garmin-stub backend
#
# Everything it serves is made up. It needs no key and no database. Inside the container it binds 0.0.0.0; compose
# publishes it on loopback only.
#
# Where the runtime image takes the stub from: `build` (default: compile it here) or `prebuilt` (CI, ADR 0044 §5.1 D8:
# the verify job already built `garmin-stub.tar` with `assemble`; `--build-arg DIST_STAGE=prebuilt` unpacks
# ci-stub/garmin-stub.tar from the build context and skips the Gradle stage). Everything after it is the same.
ARG DIST_STAGE=build

# Base images by digest, and the runtime's packages brought up to date: see backend/Dockerfile.
FROM eclipse-temurin:25-jdk@sha256:a3004be8af9de358fb952d3535a3c3475d16d32430b9dff29f91a6fb8f9c8677 AS build
WORKDIR /workspace

# Gradle wrapper and build scripts first, so dependency resolution is cached until they change. Every project of
# settings.gradle.kts needs its directory, so core, push-relay and app contribute their build scripts only.
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
COPY core/build.gradle.kts core/
COPY garmin-client/build.gradle.kts garmin-client/
COPY garmin-stub/build.gradle.kts garmin-stub/
COPY push-relay/build.gradle.kts push-relay/
COPY app/build.gradle.kts app/
# buildSrc (the Garmin spec fetch/flatten tasks, ADR 0039 phase 3 P1) is configured before any project: it needs its
# sources and the extractor it shares with garmin-client. The stub build fetches the spec from Garmin's docs site.
COPY buildSrc buildSrc
COPY garmin-client/src/buildTools garmin-client/src/buildTools
RUN chmod +x gradlew && ./gradlew --no-daemon --console=plain help -q

# The stub needs the generated models of garmin-client (its sources and the OpenAPI spec), not core or app.
COPY garmin-client/src garmin-client/src
COPY garmin-stub/src garmin-stub/src
RUN ./gradlew :garmin-stub:installDist --no-daemon --console=plain -x test

# The distribution tar has one top folder, garmin-stub/ (bin/, lib/), as installDist writes it.
FROM scratch AS prebuilt
ADD ci-stub/garmin-stub.tar /workspace/garmin-stub/build/install/

FROM ${DIST_STAGE} AS dist

FROM eclipse-temurin:25-jre@sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a AS runtime
RUN apt-get update && apt-get upgrade -y && rm -rf /var/lib/apt/lists/* /usr/bin/pebble
RUN groupadd --system --gid 10001 garmincoach \
    && useradd --system --uid 10001 --gid garmincoach --create-home --home-dir /home/garmincoach garmincoach
WORKDIR /app
COPY --from=dist --chown=garmincoach:garmincoach /workspace/garmin-stub/build/install/garmin-stub /app
USER garmincoach
ENV STUB_BIND=0.0.0.0 \
    STUB_PORT=8090 \
    JAVA_OPTS="-XX:MaxRAMPercentage=75"
EXPOSE 8090
ENTRYPOINT ["/app/bin/garmin-stub"]
