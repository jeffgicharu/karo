# syntax=docker/dockerfile:1.7
# One image recipe for every Spring Boot service. Build the jar first (./gradlew :services:<name>:bootJar),
# then: docker build -f infra/docker/service.Dockerfile --build-arg JAR=services/<name>/build/libs/<name>.jar .
#
# The jar is unpacked into Spring Boot's layers, so a code-only change rebuilds and ships just the small
# application layer; dependencies stay cached on the server.

FROM eclipse-temurin:21-jre-alpine-3.24 AS layers
WORKDIR /build
ARG JAR
COPY ${JAR} app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

FROM eclipse-temurin:21-jre-alpine-3.24
LABEL org.opencontainers.image.source="https://github.com/jeffgicharu/karo" \
      dev.jeffgicharu.karo="service"
RUN addgroup -S -g 10001 karo && adduser -S -u 10001 -G karo karo
WORKDIR /app
COPY --from=layers /build/extracted/dependencies/ ./
COPY --from=layers /build/extracted/spring-boot-loader/ ./
COPY --from=layers /build/extracted/snapshot-dependencies/ ./
COPY --from=layers /build/extracted/application/ ./
USER 10001:10001
# Memory is set per service in the compose file through JAVA_OPTS; these flags apply to every service.
ENV JAVA_BASE_OPTS="-XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError -Xss512k -XX:ReservedCodeCacheSize=64m -Djava.security.egd=file:/dev/./urandom" \
    PORT=8080
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_BASE_OPTS $JAVA_OPTS org.springframework.boot.loader.launch.JarLauncher"]
