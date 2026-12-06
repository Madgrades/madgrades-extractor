# Runs madgrades-extractor without installing Java:
#   docker run --rm -v "$PWD:/work" ghcr.io/madgrades/madgrades-extractor -o raw reports/
#   docker run --rm -v "$PWD:/work" ghcr.io/madgrades/madgrades-extractor normalize -o clean raw/

FROM maven:3.9-eclipse-temurin-21-noble AS build
# The Maven Wrapper falls back to a .tar.gz download without unzip, and its checksum is for the .zip.
RUN apt-get update && apt-get install -y --no-install-recommends unzip && rm -rf /var/lib/apt/lists/*
WORKDIR /src
COPY . .
RUN ./mvnw -q -B -DskipTests package

FROM eclipse-temurin:21-jre-noble
COPY --from=build /src/target/madgrades-extractor.jar /app/madgrades-extractor.jar
# An unprivileged user; pass -u "$(id -u):$(id -g)" to write files as yourself.
USER ubuntu
WORKDIR /work
ENTRYPOINT ["java", "-jar", "/app/madgrades-extractor.jar"]
