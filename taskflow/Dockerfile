# ---- Build stage ----
FROM eclipse-temurin:21-jdk-alpine AS builder
WORKDIR /app
# .dockerignore keeps secrets (target/, .env, logs/) out of the build context
COPY . .
RUN sh ./mvnw -DskipTests clean package

# ---- Run stage ----
FROM eclipse-temurin:21-jre-alpine
RUN apk add --no-cache curl \
    && addgroup -S app \
    && adduser -S app -G app

WORKDIR /app
COPY --from=builder --chown=app:app /app/target/taskflow-0.0.1-SNAPSHOT.jar app.jar

USER app

# Spring Boot Actuator health endpoint; binds to Render's $PORT (or 8080 locally)
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD curl -f http://localhost:${PORT:-8080}/actuator/health || exit 1

EXPOSE 8080

# Tune the JVM for a container: use up to 75% of the container's RAM
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
