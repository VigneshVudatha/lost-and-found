# Stage 1: Build WAR with Gradle inside Java 21
FROM eclipse-temurin:21-jdk AS builder

WORKDIR /app

# Copy Gradle wrapper and build config first for layer caching
COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
RUN chmod +x gradlew

# Copy application source and build WAR (zero XML)
COPY src ./src
RUN ./gradlew clean war --no-daemon

# Stage 2: Apache Tomcat 10.1 runtime (Java 21, Jakarta Servlet 6.0)
FROM tomcat:10.1-jdk21-temurin

# Deploy as ROOT.war so the app is served at http://localhost:8080/
RUN rm -rf /usr/local/tomcat/webapps/*
COPY --from=builder /app/build/libs/lost-and-found.war /usr/local/tomcat/webapps/ROOT.war

# Persistent external upload directory (mounted via Docker named volume)
RUN mkdir -p /app/uploads && chmod 755 /app/uploads

ENV UPLOAD_DIR=/app/uploads \
    COOKIE_SECURE=false

EXPOSE 8080

CMD ["catalina.sh", "run"]
