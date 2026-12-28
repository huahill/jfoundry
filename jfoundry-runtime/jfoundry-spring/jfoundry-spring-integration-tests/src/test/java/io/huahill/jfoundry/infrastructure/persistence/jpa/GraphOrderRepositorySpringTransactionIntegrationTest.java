package io.huahill.jfoundry.infrastructure.persistence.jpa;

import jakarta.persistence.EntityManager;
import io.huahill.jfoundry.application.ApplicationService;
import io.huahill.jfoundry.infrastructure.persistence.jpa.support.GraphOrder;
import io.huahill.jfoundry.infrastructure.persistence.jpa.support.GraphOrderEntity;
import io.huahill.jfoundry.infrastructure.persistence.jpa.support.GraphOrderId;
import io.huahill.jfoundry.infrastructure.persistence.jpa.support.GraphOrderMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        classes = GraphOrderRepositorySpringTransactionIntegrationTest.TestApplication.class,
        properties = {
                "spring.datasource.generate-unique-name=true",
                "spring.jpa.hibernate.ddl-auto=create-drop",
                "spring.jpa.open-in-view=false"
        })
@Transactional
class GraphOrderRepositorySpringTransactionIntegrationTest {

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private GraphOrderApplicationService applicationService;

    @Test
    void usesTransactionBoundPersistenceContextInjectedByAutoConfiguration() {
        GraphOrderId id = applicationService.persistAndModify();

        GraphOrderEntity entity = entityManager.find(GraphOrderEntity.class, id.value());
        assertThat(entity.lineSkus()).containsExactlyInAnyOrder("B", "C");
    }

    @SpringBootConfiguration(proxyBeanMethods = false)
    @EnableAutoConfiguration(excludeName = {
            "io.huahill.jfoundry.autoconfigure.outbox.persistence.OutboxJdbcAutoConfiguration",
            "io.huahill.jfoundry.autoconfigure.inbox.InboxJdbcAutoConfiguration",
            "io.huahill.jfoundry.autoconfigure.idempotency.IdempotencyJdbcAutoConfiguration",
            "io.huahill.jfoundry.autoconfigure.workflow.WorkflowJdbcAutoConfiguration"
    })
    @EntityScan(basePackageClasses = GraphOrderEntity.class)
    static class TestApplication {

        @Bean
        GraphOrderRepository graphOrderRepository(EntityManager entityManager) {
            return new GraphOrderRepository(entityManager, new GraphOrderMapper());
        }

        @Bean
        GraphOrderApplicationService graphOrderApplicationService(GraphOrderRepository repository) {
            return new GraphOrderApplicationService(repository);
        }
    }

    @ApplicationService
    public static class GraphOrderApplicationService {

        private final GraphOrderRepository repository;
        public GraphOrderApplicationService(GraphOrderRepository repository) {
            this.repository = repository;
        }

        public GraphOrderId persistAndModify() {
            GraphOrderId id = new GraphOrderId("SPRING-GRAPH-1");
            repository.add(GraphOrder.create(id, List.of("A", "B")));
            GraphOrder loaded = repository.findById(id);
            loaded.replaceLines(List.of("B", "C"));
            repository.modify(loaded);
            return id;
        }
    }

    static final class GraphOrderRepository extends
            JpaAggregateRepository<GraphOrder, GraphOrderId, GraphOrderEntity, String> {

        private GraphOrderRepository(EntityManager entityManager, GraphOrderMapper mapper) {
            super(entityManager, GraphOrderEntity.class, mapper);
        }
    }
}
