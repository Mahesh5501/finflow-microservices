# FinFlow identity-service — multi-stage build (JDK 21 + Maven → JRE 21, non-root uid 10001)
# Build from the repository root:
#   docker build -f identity-service/Dockerfile -t finflow/identity-service .
# Run:    docker run --rm -p 18081:18081 \
#           -e DB_URL=jdbc:mysql://mysql:3306/identity -e DB_USERNAME=... -e DB_PASSWORD=... \
#           -e REDIS_HOST=redis -e KAFKA_BOOTSTRAP_SERVERS=kafka:9092 -e IDENTITY_HASH_PEPPER=... \
#           -v identity-documents:/var/lib/finflow/documents -v identity-keys:/var/lib/finflow/keys \
#           finflow/identity-service

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY finflow-common/pom.xml /workspace/finflow-common/pom.xml
COPY finflow-common/src /workspace/finflow-common/src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -DskipTests -f /workspace/finflow-common/pom.xml install

WORKDIR /workspace/identity-service
COPY identity-service/pom.xml ./
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q dependency:go-offline

COPY identity-service/src ./src
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -Dmaven.test.skip=true package \
 && cp target/identity-service-*.jar /workspace/app.jar \
 && java -Djarmode=tools -jar /workspace/app.jar extract --layers --launcher --destination /workspace/extracted

FROM eclipse-temurin:21-jre-jammy AS runtime

RUN apt-get update \
 && apt-get install -y --no-install-recommends curl \
 && rm -rf /var/lib/apt/lists/* \
 && groupadd --system --gid 10001 finflow \
 && useradd --system --uid 10001 --gid finflow --home-dir /app --shell /usr/sbin/nologin finflow \
 && mkdir -p /app /var/lib/finflow/documents /var/lib/finflow/keys \
 && chown -R finflow:finflow /app /var/lib/finflow \
 && chmod 0700 /var/lib/finflow/documents /var/lib/finflow/keys

WORKDIR /app
COPY --from=build --chown=finflow:finflow /workspace/extracted/dependencies/ ./
COPY --from=build --chown=finflow:finflow /workspace/extracted/spring-boot-loader/ ./
COPY --from=build --chown=finflow:finflow /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=finflow:finflow /workspace/extracted/application/ ./

ENV SERVER_PORT=18081 \
    SPRING_PROFILES_ACTIVE=prod \
    DOCUMENT_STORAGE_DIR=/var/lib/finflow/documents \
    IDENTITY_SIGNING_KEY_PATH=/var/lib/finflow/keys/identity-signing-key.pk8 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

VOLUME ["/var/lib/finflow/documents", "/var/lib/finflow/keys"]

USER 10001:10001
EXPOSE 18081

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD curl -fsS "http://localhost:${SERVER_PORT}/actuator/health/liveness" || exit 1

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
