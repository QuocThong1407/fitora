FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

COPY --chmod=755 mvnw ./mvnw
COPY .mvn/ .mvn/
COPY pom.xml ./
COPY fitora-core-ai/ fitora-core-ai/
COPY fitora-domain-fashion/ fitora-domain-fashion/
COPY fitora-infrastructure/ fitora-infrastructure/
COPY fitora-bootstrap/ fitora-bootstrap/
COPY docs/openapi/ docs/openapi/

RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -s .mvn/settings.xml -B -ntp -pl fitora-bootstrap -am -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S fitora && adduser -S -G fitora fitora
COPY --from=build /workspace/fitora-bootstrap/target/fitora-bootstrap-*.jar /app/fitora-backend.jar

USER fitora
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/fitora-backend.jar"]
