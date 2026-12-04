FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /app

COPY pom.xml .
COPY server/pom.xml server/pom.xml
COPY client/pom.xml client/pom.xml
COPY server/src server/src

RUN mvn -pl server package -DskipTests

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

COPY --from=build /app/server/target/missy-server-2.0.0-SNAPSHOT.jar app.jar

EXPOSE 7070
CMD ["java", "-Xmx384m", "-jar", "app.jar"]
