package io.huahill.jfoundry.quarkus.integration;

import io.huahill.jfoundry.infrastructure.schema.SchemaStatusRegistry;
import io.huahill.jfoundry.infrastructure.schema.SchemaVerificationResult;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/// Verifies Quarkus startup schema verification ran before application readiness.
@QuarkusTest
class QuarkusSchemaStartupTest {

    @Inject
    SchemaStatusRegistry statusRegistry;

    @Test
    void verifiesFrameworkSchemasOnStartup() {
        assertThat(statusRegistry.outcomes()).isNotEmpty();
        assertThat(statusRegistry.overallVerdict()).isNotEqualTo(SchemaVerificationResult.Verdict.FAIL);
    }
}
