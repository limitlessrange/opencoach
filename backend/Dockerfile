# Build context: ./backend
#   docker build -t garmincoach-backend backend
#
# The Garmin Personal API key is NEVER baked into the image. Provide it at runtime: enter it in the UI (it is stored
# in ~/.config/garmin of the container user, mount a volume there to keep it), or -e GARMIN_PERSONAL_API_KEY=...,
# or mount a file and point GARMIN_PERSONAL_API_KEY_FILE at it.

# Where the runtime image takes the jar from: `build` (default: compile it here, `docker build backend`) or `prebuilt`
# (CI: the verify job already built and tested the jar; `--build-arg JAR_STAGE=prebuilt` copies it from
# ci-jar/garmincoach.jar in the build context and skips the Gradle stage entirely). Everything after it is the same.
ARG JAR_STAGE=build

FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace

# Gradle wrapper and build scripts first, so dependency resolution is cached until they change.
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
# buildSrc (the Garmin spec fetch/flatten tasks) is configured before any project: it needs its sources, and the
# extractor it shares with garmin-client.
COPY buildSrc buildSrc
COPY garmin-client/src/buildTools garmin-client/src/buildTools
COPY core/build.gradle.kts core/
COPY garmin-client/build.gradle.kts garmin-client/
# settings.gradle.kts includes garmin-stub, and Gradle needs its directory; the app image needs nothing of it.
COPY garmin-stub/build.gradle.kts garmin-stub/
COPY app/build.gradle.kts app/
RUN chmod +x gradlew && ./gradlew --no-daemon --console=plain help -q

COPY core/src core/src
COPY garmin-client/src garmin-client/src
COPY app/src app/src
RUN ./gradlew :app:bootJar --no-daemon --console=plain -x test \
    && cp app/build/libs/garmincoach.jar /workspace/application.jar

FROM scratch AS prebuilt
COPY ci-jar/garmincoach.jar /workspace/application.jar

FROM ${JAR_STAGE} AS jar

FROM eclipse-temurin:25-jre
RUN groupadd --system --gid 10001 garmincoach \
    && useradd --system --uid 10001 --gid garmincoach --create-home --home-dir /home/garmincoach garmincoach
# The key directory is created here (0700, owned by the app user) so that a named volume mounted on it inherits both.
RUN install -d -m 0700 -o garmincoach -g garmincoach /home/garmincoach/.config /home/garmincoach/.config/garmin
WORKDIR /app
# ADR 0032 section 10: the commit the image was built from, shown on a feedback issue's Server line. Empty locally.
ARG BUILD_SHA=
ENV OPENCOACH_BUILD_SHA=$BUILD_SHA
COPY --from=jar --chown=garmincoach:garmincoach /workspace/application.jar /app/application.jar
USER garmincoach
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/application.jar"]
