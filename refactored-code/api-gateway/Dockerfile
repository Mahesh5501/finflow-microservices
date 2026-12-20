# FinFlow api-gateway — multi-stage build (JDK 21 + Maven -> JRE 21), runs as non-root uid 10001.
# Build from the repository root:
#   docker build -f api-gateway/Dockerfile -t finflow/api-gateway .
# Run:    docker run --rm -p 18080:18080 finflow/api-gateway

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY finflow-common/pom.xml /workspace/finflow-common/pom.xml
COPY finflow-common/src /workspace/finflow-common/src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -DskipTests -f /workspace/finflow-common/pom.xml install

WORKDIR /workspace/api-gateway
COPY api-gateway/maven-settings.xml api-gateway/pom.xml ./
COPY api-gateway/src ./src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -s maven-settings.xml -DskipTests package \
 && cp target/api-gateway-*.jar /workspace/app.jar

FROM eclipse-temurin:21-jre-jammy AS runtime
WORKDIR /app

RUN groupadd --system --gid 10001 finflow \
 && useradd  --system --uid 10001 --gid finflow --home-dir /app --shell /usr/sbin/nologin finflow

COPY --from=build --chown=10001:10001 /workspace/app.jar /app/app.jar

USER 10001:10001
EXPOSE 18080

ENV SERVER_PORT=18080 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"

HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=5 \
    CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/${SERVER_PORT} && printf "GET /actuator/health HTTP/1.0\r\n\r\n" >&3 && grep -q UP <&3' || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
