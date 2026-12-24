FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -Dhttp.keepAlive=false -Dmaven.wagon.http.pool=false \
    -Dmaven.wagon.httpconnectionManager.ttlSeconds=120 \
    dependency:resolve dependency:resolve-plugins || true
COPY src ./src
COPY data ./data
RUN mvn -B -DskipTests -Dhttp.keepAlive=false -Dmaven.wagon.http.pool=false clean package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
COPY --from=build /app/data ./data
EXPOSE 8080
ENTRYPOINT ["java", "-Xms64m", "-Xmx350m", "-XX:+UseSerialGC", "-XX:MaxMetaspaceSize=96m", "-jar", "app.jar"]