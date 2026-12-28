package io.huahill.jfoundry.integration.nativeimage;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Import;

/// Minimal consumer application used to verify Spring Boot AOT and Native Image assembly.
@SpringBootConfiguration
@EnableAutoConfiguration(excludeName = {
        "io.huahill.jfoundry.autoconfigure.outbox.persistence.OutboxJdbcAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.inbox.InboxJdbcAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.idempotency.IdempotencyJdbcAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.workflow.WorkflowJdbcAutoConfiguration"
})
@Import(NativeSmokeResource.class)
public class NativeSmokeApplication {

    public static void main(String[] args) {
        SpringApplication.run(NativeSmokeApplication.class, args);
    }
}
