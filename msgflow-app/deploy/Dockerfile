FROM mcr.microsoft.com/openjdk/jdk:21-ubuntu@sha256:0c1f63075c607168a6ae5e387d56be3aaf729dceee0f282f684b0930153a562d
WORKDIR /app
ARG APP_JAR=target/msgflow-app-0.1.0-SNAPSHOT.jar
COPY --chown=10001:10001 ${APP_JAR} /app/msgflow.jar
ENV SERVER_ADDRESS=0.0.0.0
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/msgflow.jar"]
