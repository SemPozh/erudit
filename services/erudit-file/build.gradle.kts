apply(from = rootProject.file("gradle/service-conventions.gradle"))

dependencies {
    "implementation"(project(":platform:erudit-observability"))
    "implementation"(project(":platform:erudit-integration"))
    "implementation"("org.springframework.boot:spring-boot-starter-webmvc")
    "implementation"("org.springframework.boot:spring-boot-starter-validation")
    "implementation"("org.springframework.boot:spring-boot-starter-data-jdbc")
    "implementation"("org.springframework.boot:spring-boot-starter-flyway")
    "implementation"("org.springframework.boot:spring-boot-starter-actuator")
    "implementation"("org.springframework.cloud:spring-cloud-starter-config")
    "implementation"("org.springframework.cloud:spring-cloud-starter-netflix-eureka-client")
    "implementation"("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.1.1")
    "implementation"("io.minio:minio:8.5.17")
    "runtimeOnly"("org.postgresql:postgresql")
    "runtimeOnly"("org.flywaydb:flyway-database-postgresql")
    "testImplementation"("org.springframework.boot:spring-boot-starter-test")
    "testImplementation"("org.springframework.boot:spring-boot-starter-webmvc-test")
    "testImplementation"("org.testcontainers:testcontainers-junit-jupiter:2.0.5")
    "testImplementation"("org.testcontainers:testcontainers-postgresql:2.0.5")
    "testImplementation"("org.testcontainers:testcontainers-kafka:2.0.5")
    "testImplementation"("com.tngtech.archunit:archunit:1.5.1")
    "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
}

tasks.named<Test>("test") {
    dependsOn(":infrastructure:erudit-gateway:bootJar")
    inputs.file(rootProject.file("infrastructure/erudit-gateway/build/libs/erudit-gateway.jar"))
}
