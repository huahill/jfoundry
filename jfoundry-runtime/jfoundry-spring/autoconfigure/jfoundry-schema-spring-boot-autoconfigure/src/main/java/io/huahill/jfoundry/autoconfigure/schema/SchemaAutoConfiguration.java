package io.huahill.jfoundry.autoconfigure.schema;

import io.huahill.jfoundry.infrastructure.schema.SchemaCapabilities;
import io.huahill.jfoundry.infrastructure.schema.SchemaContractProvider;
import io.huahill.jfoundry.infrastructure.schema.SchemaManager;
import io.huahill.jfoundry.infrastructure.schema.SchemaMigrator;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import io.huahill.jfoundry.infrastructure.schema.SchemaStatusRegistry;
import io.huahill.jfoundry.infrastructure.schema.SchemaVerificationResult;
import io.huahill.jfoundry.infrastructure.schema.migrator.JdbcSchemaMigrator;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Spring Boot auto-configuration for JFoundry framework schema inspection, optional authorized
/// migration, health reporting, and low-cardinality metrics.
@AutoConfiguration(afterName = {
        "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "org.springframework.boot.jdbc.autoconfigure.DataSourceInitializationAutoConfiguration",
        "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration",
        "org.springframework.boot.liquibase.autoconfigure.LiquibaseAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.workflow.WorkflowJdbcAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.outbox.persistence.OutboxJdbcAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.inbox.InboxJdbcAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.idempotency.IdempotencyJdbcAutoConfiguration"
})
@ConditionalOnClass(SchemaManager.class)
@EnableConfigurationProperties(SchemaProperties.class)
public class SchemaAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public SchemaPolicy jfoundrySchemaPolicy(SchemaProperties properties) {
        return properties.toPolicy();
    }

    @Bean
    @ConditionalOnMissingBean
    public SchemaManager jfoundrySchemaManager() {
        return new SchemaManager();
    }

    @Bean
    @ConditionalOnMissingBean
    public SchemaStatusRegistry jfoundrySchemaStatusRegistry() {
        return new SchemaStatusRegistry();
    }

    /// Runs strictly after application database initialization (Flyway, Liquibase, spring.sql.init)
    /// and only when at least one framework or explicitly declared {@link SchemaContractProvider}
    /// is present. No database connection is opened when no storage capability is enabled.
    @Bean
    @DependsOnDatabaseInitialization
    @ConditionalOnBean({DataSource.class, SchemaContractProvider.class})
    @ConditionalOnMissingBean
    public SchemaStartupVerifier jfoundrySchemaStartupVerifier(DataSource dataSource,
                                                               List<SchemaContractProvider> providers,
                                                               SchemaManager manager,
                                                               SchemaPolicy policy,
                                                               SchemaStatusRegistry statusRegistry,
                                                               ObjectProvider<SchemaMigrator> migrators) {
        return new SchemaStartupVerifier(
                dataSource, providers, manager, policy, statusRegistry, migrators.getIfUnique());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(JdbcSchemaMigrator.class)
    static class JdbcSchemaMigratorConfiguration {

        @Bean
        @ConditionalOnBean(DataSource.class)
        @ConditionalOnMissingBean(SchemaMigrator.class)
        public SchemaMigrator jfoundryJdbcSchemaMigrator(DataSource dataSource, SchemaProperties properties) {
            return new JdbcSchemaMigrator(dataSource, properties.getLockTimeout(), properties.getStatementTimeout());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(HealthIndicator.class)
    static class SchemaHealthIndicatorConfiguration {

        @Bean
        @ConditionalOnMissingBean(name = "jfoundrySchemaHealthIndicator")
        public HealthIndicator jfoundrySchemaHealthIndicator(SchemaStatusRegistry registry) {
            return () -> {
                var verdict = registry.overallVerdict();
                // Missing recommended items stay persistently visible in details without breaking liveness.
                Health.Builder builder = verdict == SchemaVerificationResult.Verdict.FAIL
                        ? Health.down()
                        : Health.up();
                builder.withDetail("verdict", verdict.name());
                Map<String, Object> capabilities = new LinkedHashMap<>();
                for (var outcome : registry.outcomes()) {
                    var details = new LinkedHashMap<String, Object>();
                    details.put("verdict", outcome.verification().verdict().name());
                    details.put("target", outcome.report().target().targetId());
                    details.put("missingRequired", outcome.report().unsatisfiedCount(
                            io.huahill.jfoundry.infrastructure.schema.RequirementNecessity.REQUIRED));
                    details.put("missingRecommended", outcome.report().unsatisfiedCount(
                            io.huahill.jfoundry.infrastructure.schema.RequirementNecessity.RECOMMENDED));
                    details.put("warnings", outcome.verification().warningFindings().stream()
                            .map(f -> f.requirement().id() + ": " + f.detail())
                            .toList());
                    capabilities.put(outcome.report().capability() + ":" + outcome.report().target().targetId(), details);
                }
                builder.withDetail("capabilities", capabilities);
                return builder.build();
            };
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(MeterBinder.class)
    static class SchemaMetricsConfiguration {

        @Bean
        @ConditionalOnMissingBean(name = "jfoundrySchemaMeterBinder")
        public MeterBinder jfoundrySchemaMeterBinder(SchemaStatusRegistry registry) {
            return meterRegistry -> {
                for (String capability : List.of(
                        SchemaCapabilities.WORKFLOW,
                        SchemaCapabilities.OUTBOX,
                        SchemaCapabilities.INBOX,
                        SchemaCapabilities.IDEMPOTENCY)) {
                    Gauge.builder("jfoundry.schema.missing.required", registry,
                                    r -> (double) r.missingRequiredCount(capability))
                            .tag("capability", capability)
                            .description("Unsatisfied required framework schema requirements")
                            .register(meterRegistry);
                    Gauge.builder("jfoundry.schema.missing.recommended", registry,
                                    r -> (double) r.missingRecommendedCount(capability))
                            .tag("capability", capability)
                            .description("Unsatisfied recommended framework schema requirements")
                            .register(meterRegistry);
                    Gauge.builder("jfoundry.schema.migrations.pending", registry,
                                    r -> (double) r.pendingMigrationCount(capability))
                            .tag("capability", capability)
                            .description("Pending framework schema migration steps")
                            .register(meterRegistry);
                }
            };
        }
    }
}
