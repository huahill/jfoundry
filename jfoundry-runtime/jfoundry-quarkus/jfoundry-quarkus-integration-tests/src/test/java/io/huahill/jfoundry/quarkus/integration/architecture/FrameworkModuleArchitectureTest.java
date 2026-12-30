package io.huahill.jfoundry.quarkus.integration.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import io.huahill.jfoundry.test.archunit.FrameworkModuleRules;
import org.junit.jupiter.api.Test;

import java.util.List;

/// Verifies the framework module boundaries across the packaged core, shared Jakarta, and Quarkus runtime modules.
@AnalyzeClasses(packages = "io.huahill.jfoundry", importOptions = ImportOption.DoNotIncludeTests.class)
class FrameworkModuleArchitectureTest {

    @ArchTest
    static final ArchTests frameworkModuleRules = ArchTests.in(FrameworkModuleRules.class);

    @Test
    void classpathContainsTheCoreJakartaAndQuarkusRuntimeModules() throws ClassNotFoundException {
        for (String representative : List.of(
                "io.huahill.jfoundry.domain.entity.BaseEntity",
                "io.huahill.jfoundry.application.outbox.OutboxMessageStore",
                "io.huahill.jfoundry.http.HttpLogFormatter",
                "io.huahill.jfoundry.problem.ProblemCatalog",
                "io.huahill.jfoundry.infrastructure.messaging.jackson.JacksonPayloadSerializer",
                "io.huahill.jfoundry.infrastructure.event.jta.JtaDomainEventDispatchSupport",
                "io.huahill.jfoundry.infrastructure.transaction.jta.JtaTransactionRunner",
                "io.huahill.jfoundry.http.jaxrs.JaxRsHttpLoggingSupport",
                "io.huahill.jfoundry.http.jaxrs.restclient.AbstractJaxRsRestClientLoggingProvider",
                "io.huahill.jfoundry.http.jaxrs.web.AbstractJaxRsRequestCorrelationProvider",
                "io.huahill.jfoundry.infrastructure.event.quarkus.DelegatingCdiDomainEventDispatcher",
                "io.huahill.jfoundry.infrastructure.event.quarkus.persistence.QuarkusDomainEventPersistenceBridgeBinder",
                "io.huahill.jfoundry.infrastructure.outbox.quarkus.externalization.OutboxDomainEventDispatcher",
                "io.huahill.jfoundry.infrastructure.outbox.quarkus.QuarkusOutboxDispatchProducer",
                "io.huahill.jfoundry.infrastructure.outbox.quarkus.jpa.QuarkusJpaOutboxMessageStoreProducer",
                "io.huahill.jfoundry.infrastructure.workflow.quarkus.QuarkusJpaWorkflowProducer",
                "io.huahill.jfoundry.infrastructure.idempotency.quarkus.QuarkusJpaIdempotencyProducer",
                "io.huahill.jfoundry.infrastructure.inbox.quarkus.QuarkusJpaInboxProducer",
                "io.huahill.jfoundry.infrastructure.messaging.kafka.quarkus.QuarkusKafkaMessageSender",
                "io.huahill.jfoundry.infrastructure.messaging.rabbitmq.quarkus.QuarkusRabbitMessageSender",
                "io.huahill.jfoundry.infrastructure.persistence.quarkus.QuarkusAggregatePersistenceContext",
                "io.huahill.jfoundry.infrastructure.persistence.jpa.quarkus.QuarkusJpaPersistenceFailureTranslator",
                "io.huahill.jfoundry.infrastructure.transaction.quarkus.QuarkusTransactionRunner",
                "io.huahill.jfoundry.http.quarkus.HttpLoggingProvider",
                "io.huahill.jfoundry.http.quarkus.restclient.HttpLoggingRestClientBuilderListener",
                "io.huahill.jfoundry.web.quarkus.ProblemDetailsExceptionMappers")) {
            Class.forName(representative, false, getClass().getClassLoader());
        }
    }
}
