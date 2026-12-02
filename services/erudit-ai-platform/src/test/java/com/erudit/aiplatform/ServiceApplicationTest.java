package com.erudit.aiplatform;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@org.testcontainers.junit.jupiter.Testcontainers
@SpringBootTest(properties = {"eureka.client.enabled=false", "spring.cloud.config.enabled=false", "spring.config.name=isolated-test"})
class ServiceApplicationTest {
    @org.testcontainers.junit.jupiter.Container @org.springframework.boot.testcontainers.service.connection.ServiceConnection
    static final org.testcontainers.postgresql.PostgreSQLContainer DB=new org.testcontainers.postgresql.PostgreSQLContainer("postgres:17-alpine");
    @Test
    void contextLoads() {
        // Each application must start independently, without the legacy module.
    }
}
