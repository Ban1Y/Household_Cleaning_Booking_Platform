ARG MAVEN_BUILD_IMAGE=maven:3.9-eclipse-temurin-21
ARG JAVA_RUNTIME_IMAGE=eclipse-temurin:21-jre-noble

FROM ${MAVEN_BUILD_IMAGE} AS build
WORKDIR /workspace
COPY backend/ backend/
RUN mvn -B -f backend/pom.xml -DskipTests clean package

FROM ${JAVA_RUNTIME_IMAGE}
USER 0:0
WORKDIR /app
RUN install -d -o 10001 -g 10001 /data/knowledge /data/certificates
COPY --from=build /workspace/backend/jingjia-server/target/jingjia-server-1.0.0-SNAPSHOT.jar /app/app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
