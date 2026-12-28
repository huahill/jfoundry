package io.huahill.jfoundry.helidon.integration;

import io.helidon.microprofile.testing.AddBean;
import io.helidon.microprofile.testing.junit5.HelidonTest;
import io.huahill.jfoundry.infrastructure.schema.SchemaCapabilities;
import io.huahill.jfoundry.infrastructure.schema.SchemaStatusRegistry;
import io.huahill.jfoundry.infrastructure.schema.SchemaVerificationResult;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Verifies Helidon MP startup schema verification against real PostgreSQL for all active capabilities.
@Tag("middleware-integration")
@HelidonTest
@AddBean(TransactionPersistenceVerifier.class)
@AddBean(PostgreSqlDataSourceProducer.class)
class HelidonSchemaStartupTest {

    @Inject
    SchemaStatusRegistry statusRegistry;

    @Test
    void verifiesAllFourFrameworkCapabilitiesOnStartup() {
        assertEquals(SchemaVerificationResult.Verdict.PASS, statusRegistry.overallVerdict());
        assertTrue(statusRegistry.capabilities().contains(SchemaCapabilities.WORKFLOW));
        assertTrue(statusRegistry.capabilities().contains(SchemaCapabilities.OUTBOX));
        assertTrue(statusRegistry.capabilities().contains(SchemaCapabilities.INBOX));
        assertTrue(statusRegistry.capabilities().contains(SchemaCapabilities.IDEMPOTENCY));
    }
}
