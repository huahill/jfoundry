package io.huahill.jfoundry.integration.nativeimage;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/// Minimal consumer application used to verify Spring Boot AOT and Native Image assembly.
@SpringBootApplication(excludeName = {
        "io.huahill.jfoundry.autoconfigure.outbox.persistence.OutboxJdbcAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.inbox.InboxJdbcAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.idempotency.IdempotencyJdbcAutoConfiguration"
})
public class NativeSmokeApplication {

    public static void main(String[] args) {
        SpringApplication.run(NativeSmokeApplication.class, args);
    }
}
