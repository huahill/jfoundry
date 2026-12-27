package io.huahill.jfoundry.autoconfigure.observability;

import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import io.huahill.jfoundry.application.inbox.InboxMessageProcessor;
import io.huahill.jfoundry.application.lock.LockExecutor;
import io.huahill.jfoundry.application.outbox.OutboxDispatcher;
import io.huahill.jfoundry.application.outbox.OutboxRecorder;
import io.huahill.jfoundry.application.workflow.WorkflowObservation;
import io.huahill.jfoundry.application.workflow.WorkflowStore;
import io.huahill.jfoundry.infrastructure.observability.spring.JdbcObservationDataSource;
import io.huahill.jfoundry.infrastructure.observability.spring.MicrometerJFoundryObservability;
import io.huahill.jfoundry.infrastructure.observability.spring.MicrometerObservationAdvisor;
import io.huahill.jfoundry.infrastructure.observability.spring.MicrometerObservationInterceptor;
import io.huahill.jfoundry.infrastructure.observability.spring.MicrometerTracingWorkflowObservation;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.AnyNestedCondition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ConfigurationCondition;
import org.springframework.context.annotation.ImportRuntimeHints;
import org.springframework.context.annotation.Role;

import javax.sql.DataSource;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;

/// Auto-configures Micrometer Observation for JFoundry Spring operation beans.
@AutoConfiguration
@AutoConfigureAfter(name = {
        "org.springframework.boot.micrometer.observation.autoconfigure.ObservationAutoConfiguration",
        "org.springframework.boot.micrometer.tracing.autoconfigure.MicrometerTracingAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.event.outbox.DomainEventOutboxRecorderAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.inbox.InboxAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.outbox.dispatcher.OutboxDispatcherAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.lock.DistributedLockAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.workflow.WorkflowJdbcAutoConfiguration"
})
@AutoConfigureBefore(name = {
        "io.huahill.jfoundry.autoconfigure.workflow.WorkflowAutoConfiguration"
})
@ConditionalOnClass({ObservationRegistry.class, MicrometerJFoundryObservability.class, MicrometerObservationAdvisor.class})
@ConditionalOnBean(ObservationRegistry.class)
@ImportRuntimeHints(MicrometerObservationAutoConfiguration.JdbcObservationRuntimeHints.class)
public class MicrometerObservationAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public MicrometerJFoundryObservability micrometerJFoundryObservability(ObservationRegistry observationRegistry) {
        return new MicrometerJFoundryObservability(observationRegistry);
    }

    @Bean(name = MicrometerObservationAdvisor.INTERCEPTOR_BEAN_NAME)
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    @ConditionalOnMissingBean(name = MicrometerObservationAdvisor.INTERCEPTOR_BEAN_NAME)
    public MicrometerObservationInterceptor micrometerObservationInterceptor(
            MicrometerJFoundryObservability observability) {
        return new MicrometerObservationInterceptor(observability);
    }

    @Bean(name = "jfoundryMicrometerObservationAdvisor")
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    @ConditionalOnBean({ObservationRegistry.class, MicrometerObservationInterceptor.class})
    @ConditionalOnMissingBean(name = "jfoundryMicrometerObservationAdvisor")
    @Conditional(FrameworkOperationBeanCondition.class)
    public static MicrometerObservationAdvisor jfoundryMicrometerObservationAdvisor() {
        return new MicrometerObservationAdvisor();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass({WorkflowObservation.class, Tracer.class, Propagator.class})
    static class TracingWorkflowObservationConfiguration {

        @Bean
        @ConditionalOnBean({ObservationRegistry.class, Tracer.class, Propagator.class})
        @ConditionalOnMissingBean(WorkflowObservation.class)
        WorkflowObservation tracingWorkflowObservation(ObservationRegistry registry,
                                                       Tracer tracer,
                                                       Propagator propagator) {
            return new MicrometerTracingWorkflowObservation(registry, tracer, propagator);
        }
    }

    @Bean
    @ConditionalOnClass(WorkflowObservation.class)
    @ConditionalOnMissingBean(WorkflowObservation.class)
    public WorkflowObservation workflowObservation(MicrometerJFoundryObservability observability) {
        return observability.workflowObservation();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(DataSource.class)
    @ConditionalOnProperty(prefix = "jfoundry.observability.jdbc", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    static class JdbcObservationConfiguration {

        @Bean(name = "jfoundryJdbcObservationDataSourcePostProcessor")
        @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
        @ConditionalOnMissingBean(name = "jfoundryJdbcObservationDataSourcePostProcessor")
        static BeanPostProcessor jfoundryJdbcObservationDataSourcePostProcessor(
                ObjectProvider<ObservationRegistry> observationRegistry) {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                    if (bean instanceof DataSource dataSource && !(bean instanceof JdbcObservationDataSource)) {
                        return new JdbcObservationDataSource(dataSource, observationRegistry::getIfAvailable);
                    }
                    return bean;
                }
            };
        }
    }

    static final class JdbcObservationRuntimeHints implements RuntimeHintsRegistrar {

        @Override
        public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
            hints.proxies().registerJdkProxy(Connection.class);
            hints.proxies().registerJdkProxy(Statement.class);
            hints.proxies().registerJdkProxy(PreparedStatement.class);
            hints.proxies().registerJdkProxy(CallableStatement.class);
        }
    }

    static final class FrameworkOperationBeanCondition extends AnyNestedCondition {

        FrameworkOperationBeanCondition() {
            super(ConfigurationCondition.ConfigurationPhase.REGISTER_BEAN);
        }

        @ConditionalOnBean(OutboxRecorder.class)
        static final class OutboxRecorderAvailable {
        }

        @ConditionalOnBean(OutboxDispatcher.class)
        static final class OutboxDispatcherAvailable {
        }

        @ConditionalOnBean(InboxMessageProcessor.class)
        static final class InboxMessageProcessorAvailable {
        }

        @ConditionalOnBean(LockExecutor.class)
        static final class LockExecutorAvailable {
        }

        @ConditionalOnBean(WorkflowStore.class)
        static final class WorkflowStoreAvailable {
        }
    }
}
