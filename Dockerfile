# ---- build jar ----
FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /build
COPY pom.xml .
COPY src src
# cache thư viện Maven giữa các lần build; test chạy riêng bằng ./mvnw test
RUN --mount=type=cache,id=aodai-maven,target=/root/.m2 mvn -B -q package -Dmaven.test.skip=true

# ---- chạy app ----
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN adduser -S -H aodai
COPY --from=build /build/target/*.jar app.jar
USER aodai
EXPOSE 8089
ENTRYPOINT ["java", "-jar", "app.jar"]
