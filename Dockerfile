# Builds the app inside Docker, so that the demo needs no Java or Maven on the computer.
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
COPY src src
# The cache keeps the downloaded libraries for the next build. The tests need Docker themselves and run on GitHub.
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /build/target/erp-telecom-*.jar app.jar
# The app also writes its log to the folder logs.
RUN useradd --system photon && install -d -o photon logs
USER photon
EXPOSE 8001
ENTRYPOINT ["java", "-jar", "app.jar"]
