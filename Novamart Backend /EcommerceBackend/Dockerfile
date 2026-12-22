# ---------- STAGE 1: BUILD ----------
FROM maven:3.9.6-eclipse-temurin-17 AS builder

WORKDIR /app

# Cache dependencies
COPY pom.xml .
RUN mvn dependency:go-offline

# Copy source code
COPY src ./src

# Build jar
RUN mvn clean package -DskipTests


# ---------- STAGE 2: RUN ----------
FROM eclipse-temurin:17-jdk-jammy

WORKDIR /app

# Copy jar from builder
COPY --from=builder /app/target/ECommerceApplication-0.0.1-SNAPSHOT.jar app.jar

# Expose port
EXPOSE 8080

# Run app (Render uses dynamic PORT)
ENTRYPOINT ["sh","-c","java -jar app.jar --server.port=$PORT"]