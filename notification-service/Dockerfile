# FinFlow notification-service — multi-stage build (JDK 21 + Maven -> JRE 21), non-root uid 10001
# Build from the repository root:
#   docker build -f notification-service/Dockerfile -t finflow/notification-service .
# Run:    docker run --rm -p 18084:18084 --env-file ../.env finflow/notification-service

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY finflow-common/pom.xml /workspace/finflow-common/pom.xml
COPY finflow-common/src /workspace/finflow-common/src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -DskipTests -f /workspace/finflow-common/pom.xml install

WORKDIR /workspace/notification-service
COPY notification-service/pom.xml ./
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline

COPY notification-service/src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests package \
 && cp target/notification-service-*.jar /workspace/app.jar

FROM eclipse-temurin:21-jre-jammy AS runtime
WORKDIR /app

RUN apt-get update \
 && apt-get install -y --no-install-recommends curl \
 && rm -rf /var/lib/apt/lists/* \
 && groupadd --system --gid 10001 finflow \
 && useradd --system --uid 10001 --gid finflow --home-dir /app --shell /usr/sbin/nologin finflow

COPY --from=build --chown=10001:10001 /workspace/app.jar /app/app.jar

USER 10001:10001
EXPOSE 18084

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=5 \
  CMD curl -fsS http://localhost:18084/actuator/health/liveness || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
