# Build stage
FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /workspace

COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q -Dmaven.test.skip=true package

# Runtime stage
FROM eclipse-temurin:21-jre-jammy

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system warehouse \
    && useradd --system --gid warehouse --home-dir /app --shell /usr/sbin/nologin warehouse

WORKDIR /app

COPY --from=build --chown=warehouse:warehouse \
    /workspace/target/warehouse-management-system-0.0.1-SNAPSHOT.jar \
    app.jar

USER warehouse

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --retries=3 \
    CMD curl -fsS http://localhost:8080/actuator/health || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
