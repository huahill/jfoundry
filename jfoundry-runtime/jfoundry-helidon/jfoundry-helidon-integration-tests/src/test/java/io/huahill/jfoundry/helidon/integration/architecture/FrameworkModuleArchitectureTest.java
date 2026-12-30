package io.huahill.jfoundry.helidon.integration.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import io.huahill.jfoundry.test.archunit.FrameworkModuleRules;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Verifies the framework module boundaries across the packaged core, shared Jakarta, and Helidon modules.
/// The Helidon test container must not see adapters that need broker, JPA, or scheduling configuration, so the
/// POM keeps them off the classpath of the default surefire execution and runs this class in a dedicated
/// `framework-architecture` execution that sees every adapter.
@AnalyzeClasses(packages = "io.huahill.jfoundry", importOptions = ImportOption.DoNotIncludeTests.class)
class FrameworkModuleArchitectureTest {

    private static final String ADAPTER_CLASSPATH_EXECUTION =
            "configured Helidon adapters are only on the classpath of the framework-architecture surefire execution";

    @ArchTest
    static final ArchTests frameworkModuleRules = ArchTests.in(FrameworkModuleRules.class);

    @Test
    void classpathContainsTheCoreJakartaAndBaseHelidonModules() throws ClassNotFoundException {
        for (String representative : List.of(
                "io.huahill.jfoundry.domain.entity.BaseEntity",
                "io.huahill.jfoundry.application.outbox.OutboxMessageStore",
                "io.huahill.jfoundry.http.HttpLogFormatter",
                "io.huahill.jfoundry.problem.ProblemCatalog",
                "io.huahill.jfoundry.infrastructure.messaging.jackson.JacksonPayloadSerializer",
                "io.huahill.jfoundry.infrastructure.event.cdi.CdiDomainEventDispatcher",
                "io.huahill.jfoundry.infrastructure.transaction.jta.JtaTransactionRunner",
                "io.huahill.jfoundry.http.jaxrs.JaxRsHttpLoggingSupport",
                "io.huahill.jfoundry.http.jaxrs.restclient.AbstractJaxRsRestClientLoggingProvider",
                "io.huahill.jfoundry.http.jaxrs.web.AbstractJaxRsRequestCorrelationProvider",
                "io.huahill.jfoundry.infrastructure.event.helidon.CdiDomainEventDispatcherProducer",
                "io.huahill.jfoundry.infrastructure.persistence.helidon.HelidonAggregatePersistenceContext",
                "io.huahill.jfoundry.infrastructure.transaction.helidon.HelidonTransactionRunner",
                "io.huahill.jfoundry.http.helidon.HttpLoggingProvider",
                "io.huahill.jfoundry.http.helidon.restclient.HttpLoggingRestClientBuilderListener",
                "io.huahill.jfoundry.web.helidon.ProblemDetailsExceptionMappers")) {
            Class.forName(representative, false, getClass().getClassLoader());
        }
    }

    @Test
    void classpathContainsTheConfiguredHelidonAdapters() throws ClassNotFoundException {
        assumeTrue(Boolean.getBoolean("jfoundry.frameworkArchitectureClasspath"), ADAPTER_CLASSPATH_EXECUTION);
        for (String representative : List.of(
                "io.huahill.jfoundry.infrastructure.event.helidon.persistence.HelidonDomainEventPersistenceBridgeBinder",
                "io.huahill.jfoundry.infrastructure.outbox.helidon.externalization.HelidonOutboxDomainEventDispatcher",
                "io.huahill.jfoundry.infrastructure.outbox.helidon.HelidonOutboxDispatchProducer",
                "io.huahill.jfoundry.infrastructure.outbox.helidon.jpa.HelidonJpaOutboxMessageStoreProducer",
                "io.huahill.jfoundry.infrastructure.workflow.helidon.HelidonJpaWorkflowProducer",
                "io.huahill.jfoundry.infrastructure.idempotency.helidon.HelidonJpaIdempotencyProducer",
                "io.huahill.jfoundry.infrastructure.inbox.helidon.HelidonJpaInboxProducer",
                "io.huahill.jfoundry.infrastructure.messaging.kafka.helidon.HelidonKafkaMessageSender",
                "io.huahill.jfoundry.infrastructure.messaging.rabbitmq.helidon.HelidonRabbitMessageSender")) {
            Class.forName(representative, false, getClass().getClassLoader());
        }
    }
}
