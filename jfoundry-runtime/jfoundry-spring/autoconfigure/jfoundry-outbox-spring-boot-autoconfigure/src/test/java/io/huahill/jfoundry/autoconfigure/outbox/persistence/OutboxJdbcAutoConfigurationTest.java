package io.huahill.jfoundry.autoconfigure.outbox.persistence;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;

class OutboxJdbcAutoConfigurationTest {
    @Test
    void rejectsInvalidTablePrefixesBeforeAccessingAnyConnection() {
        var access = mock(JdbcConnectionAccess.class);
        assertThatIllegalArgumentException().isThrownBy(() -> new JdbcOutboxMessageStore(access, "invalid prefix"));
    }
}
