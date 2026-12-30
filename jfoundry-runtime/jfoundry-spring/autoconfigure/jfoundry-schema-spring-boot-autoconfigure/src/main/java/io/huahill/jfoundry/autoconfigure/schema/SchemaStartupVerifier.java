package io.huahill.jfoundry.autoconfigure.schema;

import io.huahill.jfoundry.infrastructure.schema.SchemaContractProvider;
import io.huahill.jfoundry.infrastructure.schema.SchemaManager;
import io.huahill.jfoundry.infrastructure.schema.SchemaMigrator;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import io.huahill.jfoundry.infrastructure.schema.SchemaReportRenderer;
import io.huahill.jfoundry.infrastructure.schema.SchemaStatusRegistry;
import io.huahill.jfoundry.infrastructure.schema.SchemaValidationException;
import io.huahill.jfoundry.infrastructure.schema.SchemaVerificationResult;
import org.jspecify.annotations.Nullable;

import javax.sql.DataSource;
import java.util.List;
import java.util.Objects;

/// Runs schema inspection, optional authorized migration, and final startup verification for all
/// enabled framework storage capabilities in a Spring Boot application.
public final class SchemaStartupVerifier {

    private static final System.Logger LOG = System.getLogger(SchemaStartupVerifier.class.getName());

    private final SchemaStatusRegistry statusRegistry;

    public SchemaStartupVerifier(DataSource dataSource,
                                 List<SchemaContractProvider> providers,
                                 SchemaManager manager,
                                 SchemaPolicy policy,
                                 SchemaStatusRegistry statusRegistry,
                                 @Nullable SchemaMigrator migrator) {
        Objects.requireNonNull(dataSource, "dataSource must not be null");
        Objects.requireNonNull(providers, "providers must not be null");
        Objects.requireNonNull(manager, "manager must not be null");
        Objects.requireNonNull(policy, "policy must not be null");
        this.statusRegistry = Objects.requireNonNull(statusRegistry, "statusRegistry must not be null");

        for (SchemaContractProvider provider : providers) {
            var outcome = manager.run(
                    dataSource,
                    provider.schemaTarget(),
                    provider.schemaDefinition(),
                    policy,
                    migrator);
            statusRegistry.record(outcome);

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

    public SchemaStatusRegistry statusRegistry() {
        return statusRegistry;
    }
}
