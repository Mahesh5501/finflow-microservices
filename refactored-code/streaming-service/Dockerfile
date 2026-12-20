# FinFlow streaming-service
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace/streaming-service
COPY streaming-service/pom.xml ./
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline
COPY streaming-service/src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests package \
 && cp target/streaming-service-*.jar /workspace/app.jar

FROM eclipse-temurin:21-jre-jammy AS runtime
WORKDIR /app
RUN groupadd --system --gid 10001 finflow \
 && useradd --system --uid 10001 --gid finflow --home-dir /app --shell /usr/sbin/nologin finflow \
 && mkdir -p /var/lib/finflow/stream \
 && chown -R finflow:finflow /var/lib/finflow
VOLUME ["/var/lib/finflow/stream"]
COPY --from=build --chown=10001:10001 /workspace/app.jar /app/app.jar
USER 10001:10001
EXPOSE 18088
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=5 \
  CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/18088 && printf "GET /actuator/health/liveness HTTP/1.0\r\n\r\n" >&3 && grep -q UP <&3' || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
