package io.huahill.jfoundry.autoconfigure;

import io.huahill.jfoundry.application.ApplicationService;
import io.huahill.jfoundry.application.event.DomainEventDispatcher;
import io.huahill.jfoundry.autoconfigure.event.DomainEventDispatchAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.aot.generate.ClassNameGenerator;
import org.springframework.aot.generate.DefaultGenerationContext;
import org.springframework.aot.generate.InMemoryGeneratedFiles;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.aot.ApplicationContextAotGenerator;
import org.springframework.javapoet.ClassName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class DomainEventDispatchAotTest {

    @Test
    void advisorDiscoveryDoesNotInitializeRuntimeDispatchers() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.register(RuntimeDispatcherConfiguration.class);
            var generationContext = new DefaultGenerationContext(
                    new ClassNameGenerator(ClassName.get(DomainEventDispatchAotTest.class)),
                    new InMemoryGeneratedFiles());

            assertThatCode(() -> new ApplicationContextAotGenerator()
                    .processAheadOfTime(context, generationContext)).doesNotThrowAnyException();

            assertThat(context.getBeanFactory().containsBeanDefinition("domainEventDispatchAdvisor")).isTrue();
            assertThat(context.getBeanFactory().containsSingleton("runtimeDispatcher")).isFalse();
            assertThat(context.getBeanFactory().containsSingleton("domainEventDispatchCoordinator")).isFalse();
        }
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
