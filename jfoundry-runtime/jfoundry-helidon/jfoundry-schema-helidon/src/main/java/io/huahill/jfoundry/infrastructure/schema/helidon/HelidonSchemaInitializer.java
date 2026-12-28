package io.huahill.jfoundry.infrastructure.schema.helidon;

import io.huahill.jfoundry.infrastructure.schema.SchemaContractProvider;
import io.huahill.jfoundry.infrastructure.schema.SchemaManager;
import io.huahill.jfoundry.infrastructure.schema.SchemaMigrator;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import io.huahill.jfoundry.infrastructure.schema.SchemaReportRenderer;
import io.huahill.jfoundry.infrastructure.schema.SchemaStatusRegistry;
import io.huahill.jfoundry.infrastructure.schema.SchemaValidationException;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.context.Initialized;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import jakarta.interceptor.Interceptor;
import org.eclipse.microprofile.config.Config;

import javax.sql.DataSource;

/// Helidon MP CDI producer and startup verifier for JFoundry framework database schemas.
///
/// Uses {@link Dependent} scope for Helidon Native CDI compatibility and observes
/// {@code @Initialized(ApplicationScoped.class)} at {@link Interceptor.Priority#LIBRARY_BEFORE}
/// so schema checks finish before background workers start.
@Dependent
public class HelidonSchemaInitializer {

    private static final System.Logger LOG = System.getLogger(HelidonSchemaInitializer.class.getName());

    @Produces
    @Singleton
    SchemaManager schemaManager() {
        return new SchemaManager();
    }

    @Produces
    @Singleton
    SchemaStatusRegistry schemaStatusRegistry() {
        return new SchemaStatusRegistry();
    }

    @Produces
    @Singleton
    SchemaPolicy schemaPolicy(Config config) {
        return HelidonSchemaConfig.from(config).policy();
    }

    void verifyOnStartup(@Observes @Priority(Interceptor.Priority.LIBRARY_BEFORE)
                         @Initialized(ApplicationScoped.class) Object event,
                         Config config,
                         SchemaManager manager,
                         SchemaStatusRegistry registry,
                         @Any Instance<DataSource> dataSources,
                         Instance<SchemaContractProvider> providers,
                         Instance<SchemaMigrator> migrators) {
        SchemaPolicy policy = HelidonSchemaConfig.from(config).policy();
        if (providers.isUnsatisfied() || dataSources.isUnsatisfied()) {
            return;
        }
        DataSource dataSource = dataSources.iterator().next();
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
                case PASS -> LOG.log(System.Logger.Level.INFO, summary);
                case WARN -> LOG.log(System.Logger.Level.WARNING, summary);
                case FAIL -> {
                    LOG.log(System.Logger.Level.ERROR, summary);
                    throw new SchemaValidationException(
                            outcome.report(), outcome.plan(), outcome.verification());
                }
            }
        }
    }
}
