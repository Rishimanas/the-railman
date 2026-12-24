FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY maven-settings.xml /root/.m2/settings.xml
COPY pom.xml .
RUN mvn -B dependency:resolve dependency:resolve-plugins || true
COPY src ./src
COPY data ./data
RUN mvn -B -DskipTests clean package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
COPY --from=build /app/data ./data
EXPOSE 8080
ENTRYPOINT ["java", "-Xms64m", "-Xmx350m", "-XX:+UseSerialGC", "-XX:MaxMetaspaceSize=96m", "-jar", "app.jar"]