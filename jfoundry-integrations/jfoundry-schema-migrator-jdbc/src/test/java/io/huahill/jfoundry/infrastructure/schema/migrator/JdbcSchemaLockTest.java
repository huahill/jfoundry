package io.huahill.jfoundry.infrastructure.schema.migrator;

import io.huahill.jfoundry.infrastructure.schema.SchemaTarget;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JdbcSchemaLockTest {

    @Test
    void computesIdenticalLockKeysAcrossDatasourceAliasesAndWithinMySqlLengthLimit() {
        var alias1 = new SchemaTarget("primary-ds", null, "public", "jfoundry_", null, true);
        var alias2 = new SchemaTarget("worker-ds", null, "public", "jfoundry_", null, true);
        var otherPrefix = new SchemaTarget("primary-ds", null, "public", "tenant_a_", null, true);

        String scope1 = alias1.canonicalLockScope("orders", "public");
        String scope2 = alias2.canonicalLockScope("orders", "public");
        String scopeOther = otherPrefix.canonicalLockScope("orders", "public");

        assertThat(scope1).isEqualTo(scope2);
        assertThat(scope1).isNotEqualTo(scopeOther);
        assertThat(JdbcSchemaLock.pgLockKey(scope1)).isEqualTo(JdbcSchemaLock.pgLockKey(scope2));
        assertThat(JdbcSchemaLock.pgLockKey(scope1)).isNotEqualTo(JdbcSchemaLock.pgLockKey(scopeOther));

        String mysqlName = JdbcSchemaLock.mysqlLockName(scope1);
        assertThat(mysqlName).hasSizeLessThanOrEqualTo(64).startsWith("jf_schema_");
        assertThat(mysqlName).isEqualTo(JdbcSchemaLock.mysqlLockName(scope2));
        assertThat(mysqlName).isNotEqualTo(JdbcSchemaLock.mysqlLockName(scopeOther));
    }

    @Test
    void staysFreeOfSpringAndFlywayDependencies() {
        for (String forbidden : new String[]{
                "org.springframework.context.ApplicationContext",
                "org.flywaydb.core.Flyway",
                "liquibase.Liquibase"
        }) {
            assertThat(isPresent(forbidden)).as("migrator must not depend on %s", forbidden).isFalse();
        }
    }

    private static boolean isPresent(String className) {
        try {
            Class.forName(className, false, JdbcSchemaLockTest.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }
}
