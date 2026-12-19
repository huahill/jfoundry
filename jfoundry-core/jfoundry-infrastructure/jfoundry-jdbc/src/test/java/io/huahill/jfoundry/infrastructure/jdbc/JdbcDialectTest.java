package io.huahill.jfoundry.infrastructure.jdbc;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JdbcDialectTest {
    @Test
    void acceptsOnlyKnownDatabaseProducts() {
        assertEquals(JdbcDialect.MYSQL, JdbcDialect.forProduct("MySQL"));
        assertEquals(JdbcDialect.POSTGRESQL, JdbcDialect.forProduct("PostgreSQL"));
        assertEquals(JdbcDialect.H2, JdbcDialect.forProduct("H2"));
        assertThrows(IllegalArgumentException.class, () -> JdbcDialect.forProduct("Unknown"));
    }
}
