# ---- Build stage: compile and package the Spring Boot jar ----
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /app
# Dependencies first, so they are cached until pom.xml changes.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src src
RUN mvn -B -q package -DskipTests

# ---- Run stage: only the JRE and the jar ----
FROM eclipse-temurin:25-jre
WORKDIR /app
# Run as an unprivileged user; uploads go to /data/uploads (mount a persistent volume there).
RUN useradd --system --uid 10001 gunasotrack \
    && mkdir -p /data/uploads \
    && chown -R gunasotrack /data
COPY --from=build /app/target/gunasotrack-*.jar app.jar
USER gunasotrack
# Production defaults: uploads on the volume, cached templates, one JSON log line per event (ECS format).
# JAVA_TOOL_OPTIONS sizes the JVM; a host with little memory can override it (see docs/deployment.md).
ENV STORAGE_DIR=/data/uploads \
    SPRING_THYMELEAF_CACHE=true \
    LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
EXPOSE 8080
# The platform's health check should call GET /actuator/health.
ENTRYPOINT ["java", "-jar", "app.jar"]
