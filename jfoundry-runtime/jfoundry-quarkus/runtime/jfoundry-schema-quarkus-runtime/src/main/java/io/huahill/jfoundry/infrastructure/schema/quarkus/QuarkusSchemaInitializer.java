package io.huahill.jfoundry.infrastructure.schema.quarkus;

import io.huahill.jfoundry.infrastructure.schema.SchemaContractProvider;
import io.huahill.jfoundry.infrastructure.schema.SchemaManager;
import io.huahill.jfoundry.infrastructure.schema.SchemaMigrator;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import io.huahill.jfoundry.infrastructure.schema.SchemaReportRenderer;
import io.huahill.jfoundry.infrastructure.schema.SchemaStatusRegistry;
import io.huahill.jfoundry.infrastructure.schema.SchemaValidationException;
import io.quarkus.arc.DefaultBean;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import jakarta.interceptor.Interceptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;

/// Quarkus CDI producer and startup verifier for JFoundry framework database schemas.
///
/// Observes {@link StartupEvent} at {@link Interceptor.Priority#LIBRARY_BEFORE} so schema checks run
/// before background workflow/outbox workers start, and opens no database connection when no
/// {@link SchemaContractProvider} bean is active.
@ApplicationScoped
public final class QuarkusSchemaInitializer {

    private static final Logger LOG = LoggerFactory.getLogger(QuarkusSchemaInitializer.class);

    @Produces
    @DefaultBean
    @Singleton
    SchemaManager schemaManager() {
        return new SchemaManager();
    }

    @Produces
    @DefaultBean
    @Singleton
    SchemaStatusRegistry schemaStatusRegistry() {
        return new SchemaStatusRegistry();
    }

    @Produces
    @DefaultBean
    @Singleton
    SchemaPolicy schemaPolicy(QuarkusSchemaConfig config) {
        return QuarkusSchemaConfig.toPolicy(config);
    }

    void verifyOnStartup(@Observes @Priority(Interceptor.Priority.LIBRARY_BEFORE) StartupEvent event,
                         QuarkusSchemaConfig config,
                         SchemaManager manager,
                         SchemaStatusRegistry registry,
                         Instance<DataSource> dataSources,
                         Instance<SchemaContractProvider> providers,
                         Instance<SchemaMigrator> migrators) {
        SchemaPolicy policy = QuarkusSchemaConfig.toPolicy(config);
        if (providers.isUnsatisfied()) {
            return;
        }
        if (dataSources.isUnsatisfied()) {
            return;
        }
        DataSource dataSource = dataSources.get();
        SchemaMigrator migrator = migrators.isResolvable() ? migrators.get() : null;

        for (SchemaContractProvider provider : providers) {
            var outcome = manager.run(
                    dataSource,
                    provider.schemaTarget(),
                    provider.schemaDefinition(),
                    policy,
                    migrator);
            registry.record(outcome);

            String summary = SchemaReportRenderer.renderText(
                    outcome.report(), outcome.plan(), outcome.verification());
            switch (outcome.verification().verdict()) {
                case PASS -> LOG.info("{}", summary);
                case WARN -> LOG.warn("{}", summary);
                case FAIL -> {
                    LOG.error("{}", summary);
                    throw new SchemaValidationException(
                            outcome.report(), outcome.plan(), outcome.verification());
                }
            }
        }
    }
}
