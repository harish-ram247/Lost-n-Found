# Build stage: the official Gradle image has the same Gradle version as the wrapper
# (gradle/wrapper/gradle-wrapper.properties) preinstalled, so nothing is downloaded here.
# Keep the two versions in step when upgrading.
FROM gradle:9.9.3-jdk21 AS build
WORKDIR /src
COPY settings.gradle.kts build.gradle.kts ./
# Download dependencies in their own layer so code changes don't re-download them
RUN gradle dependencies --no-daemon > /dev/null
COPY src src
# Tests run in CI with Testcontainers; the image build skips them
RUN gradle bootJar --no-daemon -x test

# Run stage: only the JRE and the jar, as a non-root user
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --no-create-home app \
    # Photo folder, owned by the app user so the mounted volume is writable (decision 0013)
    && mkdir -p /data/photos && chown app /data/photos
COPY --from=build /src/build/libs/app.jar app.jar
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
