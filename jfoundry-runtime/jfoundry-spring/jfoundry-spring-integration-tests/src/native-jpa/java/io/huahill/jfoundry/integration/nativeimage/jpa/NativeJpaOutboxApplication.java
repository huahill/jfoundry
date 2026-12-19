package io.huahill.jfoundry.integration.nativeimage.jpa;

import io.huahill.jfoundry.application.workflow.*;
import io.huahill.jfoundry.domain.workflow.ContextKey;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition;
import io.huahill.jfoundry.domain.workflow.WorkflowStatus;
import org.springframework.boot.ApplicationRunner;
import io.huahill.jfoundry.application.ApplicationService;
import io.huahill.jfoundry.application.event.DomainEventContext;
import io.huahill.jfoundry.application.event.externalization.DomainEventExternalizer;
import io.huahill.jfoundry.application.event.externalization.ExternalizedEvent;
import io.huahill.jfoundry.domain.entity.agg.BaseAggregateRoot;
import io.huahill.jfoundry.domain.event.BaseDomainEvent;
import org.jmolecules.ddd.types.Identifier;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ImportRuntimeHints;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/// Consumer fixture for application-service AOT discovery and transactional JPA Outbox recording.
@SpringBootApplication
@RegisterReflectionForBinding(NativeJpaOutboxApplication.OrderCreatedPayload.class)
@ImportRuntimeHints(NativeJpaOutboxApplication.MigrationsHints.class)
public class NativeJpaOutboxApplication {

    public static void main(String[] args) {
        SpringApplication.run(NativeJpaOutboxApplication.class, args);
    }

    static class MigrationsHints implements RuntimeHintsRegistrar {
        @Override
        public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
            hints.resources().registerPattern("native-jpa/migrations/*.sql");
        }
    }

    @Bean
    OrderApplicationService orderApplicationService(DomainEventContext context, JdbcTemplate jdbc) {
        return new OrderApplicationService(context, jdbc);
    }

    @Bean
    DomainEventExternalizer<OrderCreated> orderCreatedExternalizer() {
        return new DomainEventExternalizer<>() {
            @Override
            public Class<OrderCreated> sourceEventType() {
                return OrderCreated.class;
            }

            @Override
            public List<ExternalizedEvent> externalize(OrderCreated event) {
                return List.of(new ExternalizedEvent(
                        "native.orders", "native.order.created.v1", new OrderCreatedPayload(event.orderId),
                        event.orderId, "NativeOrder", event.orderId, 1L));
            }
        };
    }

    @ApplicationService
    static class OrderApplicationService {
        private final DomainEventContext context;
        private final JdbcTemplate jdbc;

        OrderApplicationService(DomainEventContext context, JdbcTemplate jdbc) {
            this.context = context;
            this.jdbc = jdbc;
        }

        @Transactional
        public void create(String id, boolean fail) {
            jdbc.update("insert into native_order (id) values (?)", id);
            context.register(Order.create(id));
            if (fail) {
                throw new OrderRejectedException();
            }
        }
    }

    static final class Order extends BaseAggregateRoot<Order, OrderId> {
        private Order(OrderId id) {
            super(id);
        }

        static Order create(String id) {
            Order order = new Order(new OrderId(id));
            order.recordEvent(new OrderCreated(id));
            return order;
        }
    }

    record OrderId(String value) implements Identifier {
    }

    static final class OrderCreated extends BaseDomainEvent {
        private final String orderId;

        OrderCreated(String orderId) {
            this.orderId = orderId;
        }
    }

    record OrderCreatedPayload(String orderId) {
    }

    static final class OrderRejectedException extends RuntimeException {
    }

    @Bean
    Handlers workflowHandlers() {
        var handlers = new Handlers();
        handlers.register("record", context -> TaskResult.success().output(ContextKey.longKey("tenant"), 42L));
        return handlers;
    }

    @Bean
    ApplicationRunner verifyWorkflow(WorkflowEngine engine) {
        return arguments -> {
            if (!arguments.containsOption("verify.workflow")) return;
            var requested = arguments.getOptionValues("verify.workflow");
            String id;
            if (requested.isEmpty()) {
                id = engine.submit(new WorkflowDefinition("native",
                        WorkflowDefinition.sequence("root", WorkflowDefinition.task("one", "record")), 1));
                try (var runtime = new WorkflowRuntime(engine, "native", 1, Runnable::run, error -> { throw error; })) {
                    runtime.dispatch();
                }
            } else {
                id = requested.getFirst();
            }
            var result = engine.find(id).orElseThrow().workflow();
            if (result.status() != WorkflowStatus.SUCCEEDED
                    || result.context().require(ContextKey.longKey("tenant")) != 42L) {
                throw new IllegalStateException("Native workflow could not reload persisted output");
            }
            System.out.println("Verified workflow " + id);
        };
    }
}
