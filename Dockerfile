FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src src
RUN mvn -q -DskipTests package && java -Djarmode=tools -jar target/domowka.jar extract --destination out

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/out .
# Archiwum klas (CDS) skraca start, co ma znaczenie na słabym darmowym serwerze.
RUN java -XX:+UseSerialGC -XX:ArchiveClassesAtExit=app.jsa -Dspring.context.exit=onRefresh -jar domowka.jar
EXPOSE 8080
CMD ["java", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-XX:MaxRAMPercentage=45", "-Xss512k", "-XX:SharedArchiveFile=app.jsa", "-jar", "domowka.jar"]
