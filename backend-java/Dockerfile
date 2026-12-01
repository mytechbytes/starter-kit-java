# syntax=docker/dockerfile:1
FROM maven:3.10.0-eclipse-temurin-25 AS build
WORKDIR /src
# The libraries first, so that a change to the code does not fetch them again.
COPY pom.xml .
RUN mvn --batch-mode --no-transfer-progress --quiet dependency:go-offline
COPY src src
RUN mvn --batch-mode --no-transfer-progress --quiet package -DskipTests
RUN mkdir /out-data

# Only Java and the program: no shell, no package manager, not root.
FROM gcr.io/distroless/java25-debian13:nonroot
COPY --from=build /src/target/starterkit.jar /app.jar
# Uploaded files. A volume mounted here starts with this ownership, so the program can write to it.
COPY --from=build --chown=nonroot:nonroot /out-data /data
ENV STORAGE_PATH=/data
USER nonroot:nonroot
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=10s --start-period=60s CMD ["/usr/bin/java", "-XX:TieredStopAtLevel=1", "-jar", "/app.jar", "healthcheck"]
ENTRYPOINT ["/usr/bin/java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app.jar"]
CMD ["serve"]
