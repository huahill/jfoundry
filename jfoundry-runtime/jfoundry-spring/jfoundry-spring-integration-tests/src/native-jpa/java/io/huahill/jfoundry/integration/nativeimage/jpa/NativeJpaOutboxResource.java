package io.huahill.jfoundry.integration.nativeimage.jpa;

import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
class NativeJpaOutboxResource {
    private final NativeJpaOutboxApplication.OrderApplicationService orders;
    private final OutboxMessageStore outbox;

    NativeJpaOutboxResource(NativeJpaOutboxApplication.OrderApplicationService orders, OutboxMessageStore outbox) {
        this.orders = orders;
        this.outbox = outbox;
    }

    @GetMapping("/jfoundry/native/jpa/ready")
    String ready() throws Exception {
        if (!(outbox instanceof JdbcOutboxMessageStore)) {
            throw new IllegalStateException("The consumer must use the JPA Outbox store.");
        }
        // Constructing an HTTPS URL requires its protocol handler in the native image.
        return URI.create("https://example.invalid/native").toURL().getProtocol();
    }

    @PostMapping("/jfoundry/native/jpa/orders/{id}")
    String create(@PathVariable String id) {
        orders.create(id, false);
        return "committed";
    }

    @PostMapping("/jfoundry/native/jpa/rejected-orders/{id}")
    ResponseEntity<String> reject(@PathVariable String id) {
        try {
            orders.create(id, true);
            throw new IllegalStateException("The rejected order unexpectedly committed.");
        } catch (NativeJpaOutboxApplication.OrderRejectedException expected) {
            return ResponseEntity.status(409).body("rolled-back");
        }
    }
}
