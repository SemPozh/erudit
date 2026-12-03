apply(from = rootProject.file("gradle/service-conventions.gradle"))

dependencies {
    "testImplementation"(project(":infrastructure:erudit-gateway"))
    "testImplementation"(project(":services:erudit-content"))
    "implementation"("io.minio:minio:8.6.0")
    "implementation"("org.springframework.boot:spring-boot-starter-kafka")
    "testImplementation"("com.tngtech.archunit:archunit:1.5.1")
    "testImplementation"("org.testcontainers:testcontainers-kafka:2.0.5")
    "implementation"(project(":platform:erudit-observability"))
    "implementation"(project(":platform:erudit-integration"))
    "implementation"("org.springframework.cloud:spring-cloud-starter-netflix-eureka-client")
    "implementation"("org.springframework.boot:spring-boot-starter-actuator")
    "implementation"("org.springframework.boot:spring-boot-starter-webmvc")
    "implementation"("org.springframework.boot:spring-boot-starter-validation")
    "implementation"("org.springframework.boot:spring-boot-starter-data-jdbc")
    "implementation"("org.springframework.boot:spring-boot-starter-flyway")
    "implementation"("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.1.1")
    "implementation"("org.springframework.boot:spring-boot-starter")
    "implementation"("org.springframework.cloud:spring-cloud-starter-config")
    "implementation"("org.springframework.retry:spring-retry")
    "implementation"("org.springframework.boot:spring-boot-starter-aspectj")
    "testImplementation"("org.springframework.boot:spring-boot-starter-test")
    "testImplementation"("org.springframework.boot:spring-boot-starter-webmvc-test")
    "testImplementation"("org.springframework.boot:spring-boot-testcontainers")
    "testImplementation"("org.testcontainers:testcontainers-junit-jupiter:2.0.5")
    "testImplementation"("org.testcontainers:testcontainers-postgresql:2.0.5")
    "runtimeOnly"("org.postgresql:postgresql")
    "runtimeOnly"("org.flywaydb:flyway-database-postgresql")
    "compileOnly"("org.projectlombok:lombok:1.18.42")
    "annotationProcessor"("org.projectlombok:lombok:1.18.42")
    "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
}

val buildTestMinioImage = tasks.register<Exec>("buildTestMinioImage") {
    commandLine("docker", "build", "-t", "erudit-minio-test:latest", rootProject.file("docker/minio").absolutePath)
}

tasks.named<Test>("test") {
    dependsOn(buildTestMinioImage)
}
