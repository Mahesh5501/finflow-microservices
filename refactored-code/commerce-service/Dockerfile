# FinFlow commerce-service — multi-stage build (JDK 21 + Maven -> JRE 21), runs as non-root uid 10001.
# Build from the repository root:
#   docker build -f commerce-service/Dockerfile -t finflow/commerce-service .
# Run:    docker run --rm -p 18083:18083 -e DB_URL=... -e DB_USERNAME=... -e DB_PASSWORD=... finflow/commerce-service

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY finflow-common/pom.xml /workspace/finflow-common/pom.xml
COPY finflow-common/src /workspace/finflow-common/src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -DskipTests -f /workspace/finflow-common/pom.xml install

WORKDIR /workspace/commerce-service
COPY commerce-service/maven-settings.xml commerce-service/pom.xml ./
COPY commerce-service/src ./src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -s maven-settings.xml -DskipTests package \
 && cp target/commerce-service-*.jar /workspace/app.jar

FROM eclipse-temurin:21-jre-jammy AS runtime
WORKDIR /app

RUN apt-get update \
 && apt-get install -y --no-install-recommends curl \
 && rm -rf /var/lib/apt/lists/* \
 && groupadd --system --gid 10001 finflow \
 && useradd  --system --uid 10001 --gid finflow --home-dir /app --shell /usr/sbin/nologin finflow

COPY --from=build --chown=10001:10001 /workspace/app.jar /app/app.jar

USER 10001:10001
EXPOSE 18083

ENV SERVER_PORT=18083 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=5 \
    CMD curl -fsS "http://127.0.0.1:${SERVER_PORT}/actuator/health" || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
