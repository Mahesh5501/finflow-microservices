# FinFlow credit-service — multi-stage build (JDK 21 + Maven → JRE 21, non-root uid 10001)
# Build from the repository root:
#   docker build -f credit-service/Dockerfile -t finflow/credit-service .
# Run:    docker run --rm -p 18086:18086 \
#           -e DB_URL=jdbc:mysql://mysql:3306/credit -e DB_USERNAME=lending_svc -e DB_PASSWORD=... \
#           -e KAFKA_BOOTSTRAP_SERVERS=kafka:9092 -e IDENTITY_JWKS_URL=http://identity-service:18081/.well-known/jwks.json \
#           -e CARD_PAN_HMAC_KEY=... -e INTERNAL_API_TOKEN=... \
#           finflow/credit-service

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY finflow-common/pom.xml /workspace/finflow-common/pom.xml
COPY finflow-common/src /workspace/finflow-common/src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -DskipTests -f /workspace/finflow-common/pom.xml install

WORKDIR /workspace/credit-service
COPY credit-service/pom.xml ./
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q dependency:go-offline

COPY credit-service/src ./src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -Dmaven.test.skip=true package \
 && cp target/credit-service-*.jar /workspace/credit-service.jar \
 && java -Djarmode=tools -jar /workspace/credit-service.jar extract --layers --launcher --destination /workspace/extracted

FROM eclipse-temurin:21-jre-jammy AS runtime

LABEL org.opencontainers.image.title="finflow/credit-service" \
      org.opencontainers.image.description="FinFlow credit-service: credit cards (scoring, issuance, PIN, billing, disputes) and personal loans" \
      org.opencontainers.image.vendor="FinFlow"

RUN apt-get update \
 && apt-get install -y --no-install-recommends curl \
 && rm -rf /var/lib/apt/lists/* \
 && groupadd --system --gid 10001 finflow \
 && useradd --system --uid 10001 --gid finflow --home-dir /app --shell /usr/sbin/nologin finflow \
 && mkdir -p /app \
 && chown -R finflow:finflow /app

WORKDIR /app
COPY --from=build --chown=finflow:finflow /workspace/extracted/dependencies/ ./
COPY --from=build --chown=finflow:finflow /workspace/extracted/spring-boot-loader/ ./
COPY --from=build --chown=finflow:finflow /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=finflow:finflow /workspace/extracted/application/ ./

ENV SERVER_PORT=18086 \
    SPRING_PROFILES_ACTIVE=prod \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError -Duser.timezone=UTC"

USER 10001:10001
EXPOSE 18086

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD curl -fsS "http://localhost:${SERVER_PORT}/actuator/health/liveness" || exit 1

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
