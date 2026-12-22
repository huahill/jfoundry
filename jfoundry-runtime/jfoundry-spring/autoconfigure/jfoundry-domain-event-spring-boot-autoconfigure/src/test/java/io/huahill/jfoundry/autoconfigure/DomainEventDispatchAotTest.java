package io.huahill.jfoundry.autoconfigure;

import io.huahill.jfoundry.application.ApplicationService;
import io.huahill.jfoundry.application.event.DomainEventDispatcher;
import io.huahill.jfoundry.autoconfigure.event.DomainEventDispatchAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.aot.AbstractAotProcessor.Settings;
import org.springframework.context.aot.ContextAotProcessor;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.javapoet.ClassName;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DomainEventDispatchAotTest {

    @Test
    void advisorDiscoveryDoesNotInitializeRuntimeDispatchers(@TempDir Path output) {
        var settings = Settings.builder()
                .sourceOutput(output.resolve("sources"))
                .resourceOutput(output.resolve("resources"))
                .classOutput(output.resolve("classes"))
                .groupId("io.huahill.jfoundry")
                .artifactId("domain-event-dispatch-test")
                .build();

        new ContextAotProcessor(RuntimeDispatcherConfiguration.class, settings) {
            @Override
            protected GenericApplicationContext prepareApplicationContext(Class<?> applicationClass) {
                var context = new AnnotationConfigApplicationContext();
                context.register(applicationClass);
                return context;
            }

            @Override
            protected ClassName performAotProcessing(GenericApplicationContext context) {
                var initializer = super.performAotProcessing(context);
                // Inspect singletons before the processor closes the context.
                var beans = context.getBeanFactory();
                assertThat(beans.containsBeanDefinition("domainEventDispatchAdvisor")).isTrue();
                assertThat(beans.containsSingleton("runtimeDispatcher")).isFalse();
                assertThat(beans.containsSingleton("domainEventDispatchCoordinator")).isFalse();
                return initializer;
            }
        }.process();
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({AopAutoConfiguration.class, DomainEventDispatchAutoConfiguration.class})
    static class RuntimeDispatcherConfiguration {

        @Bean
        TestApplicationService applicationService() {
            return new TestApplicationService();
        }

        @Bean
        DomainEventDispatcher runtimeDispatcher() {
            throw new IllegalStateException("AOT must not initialize runtime dispatcher resources.");
        }
    }

    @ApplicationService
    static class TestApplicationService {
        public void execute() {
        }
    }
}
