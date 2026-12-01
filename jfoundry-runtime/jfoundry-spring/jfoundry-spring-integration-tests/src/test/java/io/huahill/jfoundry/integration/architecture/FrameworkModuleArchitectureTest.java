package io.huahill.jfoundry.integration.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import io.huahill.jfoundry.test.archunit.FrameworkModuleRules;
import org.junit.jupiter.api.Test;

import java.util.List;

/// Verifies the framework module boundaries across the packaged core, infrastructure, and Spring modules.
@AnalyzeClasses(packages = "io.huahill.jfoundry", importOptions = ImportOption.DoNotIncludeTests.class)
class FrameworkModuleArchitectureTest {

    @ArchTest
    static final ArchTests frameworkModuleRules = ArchTests.in(FrameworkModuleRules.class);

    @Test
    void classpathContainsTheCoreInfrastructureAndSpringModules() throws ClassNotFoundException {
        for (String representative : List.of(
                "io.huahill.jfoundry.domain.entity.BaseEntity",
                "io.huahill.jfoundry.application.outbox.OutboxMessageStore",
                "io.huahill.jfoundry.http.HttpLogFormatter",
                "io.huahill.jfoundry.problem.ProblemCatalog",
                "io.huahill.jfoundry.infrastructure.messaging.jackson.JacksonPayloadSerializer",
                "io.huahill.jfoundry.infrastructure.observability.otel.OpenTelemetryJFoundryObservability",
                "io.huahill.jfoundry.infrastructure.messaging.spring.sender.SpringRabbitMessageSender",
                "io.huahill.jfoundry.infrastructure.event.spring.dispatcher.SpringApplicationEventDispatcher",
                "io.huahill.jfoundry.infrastructure.observability.spring.MicrometerJFoundryObservability",
                "io.huahill.jfoundry.http.spring.HttpLoggingSupport",
                "io.huahill.jfoundry.http.spring.client.HttpLoggingInterceptor",
                "io.huahill.jfoundry.web.spring.client.RestClientSupport",
                "io.huahill.jfoundry.web.spring.filter.HttpLoggingFilter",
                "io.huahill.jfoundry.webmvc.spring.ProblemDetailsExceptionHandler",
                "io.huahill.jfoundry.autoconfigure.messaging.kafka.KafkaMessageSenderAutoConfiguration")) {
            Class.forName(representative, false, getClass().getClassLoader());
        }
    }
}
