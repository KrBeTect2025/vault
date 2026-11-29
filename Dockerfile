# Build: compile and package the jar (tests run in CI, not here).
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package

# Run: a small JRE image, as a non-root user.
FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 vault
WORKDIR /app
COPY --from=build /src/target/vault-*.jar app.jar
USER vault
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
