# FinFlow api-gateway — multi-stage build (JDK 21 + Maven → JRE 21)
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
COPY api-gateway/pom.xml ./
COPY api-gateway/src ./src

RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -DskipTests package

FROM eclipse-temurin:21-jre-jammy AS runtime
WORKDIR /app

RUN groupadd --system --gid 10001 finflow \
 && useradd  --system --uid 10001 --gid finflow --home-dir /app --shell /usr/sbin/nologin finflow

COPY --from=build /workspace/target/api-gateway-*.jar /app/app.jar
RUN chown finflow:finflow /app/app.jar

USER finflow
EXPOSE 18080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
