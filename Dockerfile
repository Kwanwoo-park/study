FROM bellsoft/liberica-openjdk-alpine:17 AS builder
WORKDIR /app
COPY . .
ARG GIT_COMMIT
ARG STUDY_RELEASE_VERSION
RUN chmod +x gradlew && ./gradlew bootJar -PbuildCommit="$GIT_COMMIT"

FROM eclipse-temurin:17-jre-jammy
ARG GIT_COMMIT
LABEL org.opencontainers.image.revision="$GIT_COMMIT"
WORKDIR /app
COPY --from=builder /app/build/libs/study-0.0.1-SNAPSHOT.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
