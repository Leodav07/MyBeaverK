FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY . .

RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -q package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/target/*.jar app.jar
VOLUME /app/data
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]