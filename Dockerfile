FROM maven:3.10.3-amazoncorretto-25-debian-trixie@sha256:f5941714d309533a67bcaf90b391187003c9f5666cbb87440cb7c13c29212785 AS tests
WORKDIR /workspace
COPY .mvn/ .mvn/
COPY pom.xml .
COPY src/ src/
CMD ["mvn", "-B", "-ntp", "clean", "verify"]

FROM tests AS build
RUN --mount=type=cache,target=/root/.m2/repository,sharing=locked mvn -B -ntp package

FROM amazoncorretto:25.0.5-al2023-headless@sha256:139e137ea624fc22e13e389edbd778087426f1fc03b47ee42ea85e25f63ef7e7 AS service
WORKDIR /app
COPY --from=build /workspace/target/review-intelligence.jar .
USER 10001:10001
ENTRYPOINT ["java", "-jar", "review-intelligence.jar"]
