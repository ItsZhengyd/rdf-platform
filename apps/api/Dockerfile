FROM gradle:9.5.1-jdk25 AS build
WORKDIR /workspace
COPY settings.gradle.kts build.gradle.kts ./
COPY modules/ontology-core modules/ontology-core
COPY ontology ontology
COPY apps/api apps/api
RUN --mount=type=cache,target=/home/gradle/.gradle \
    gradle :apps:api:bootJar --no-daemon
RUN --mount=type=cache,target=/home/gradle/.gradle \
    gradle test --no-daemon

FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 rdf
WORKDIR /app
COPY --from=build /workspace/apps/api/build/libs/api-*.jar app.jar
RUN mkdir -p /app/data/uploads && chown -R rdf /app
USER rdf
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
