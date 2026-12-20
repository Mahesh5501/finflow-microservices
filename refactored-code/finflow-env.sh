# Host development only (Docker users need nothing: see start.sh).
# System JAVA_HOME is often Liberica 8 — FinFlow needs Temurin 21 (Spring Boot 3.5 / --release 21)
export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-21.0.12.101-hotspot"
export PATH="$JAVA_HOME/bin:$PATH"
hash -r
java -version 2>&1 | head -1

# Ports: gateway 18080, identity 18081, wallet 18082, commerce 18083, notification 18084,
# banking 18085, credit 18086, chat 18087, streaming 18088, web app 8080 (Docker) / 5173 (dev).
# Infrastructure: ./scripts/run-infra.sh (MySQL 3307, Redis 6379, Kafka 9092, Mailpit 8025).
# Credentials are generated into .env by scripts/init-env.sh.
