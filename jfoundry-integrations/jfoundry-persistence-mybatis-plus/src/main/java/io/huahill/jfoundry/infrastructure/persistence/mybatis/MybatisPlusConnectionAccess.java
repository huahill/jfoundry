package io.huahill.jfoundry.infrastructure.persistence.mybatis;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import org.apache.ibatis.session.SqlSession;

import java.sql.Connection;
import java.util.Objects;
import java.util.function.Function;

/// Uses the transaction-bound SqlSession. The application retains ownership of the session and connection.
public final class MybatisPlusConnectionAccess implements JdbcConnectionAccess {
    private final SqlSession session;

    public MybatisPlusConnectionAccess(SqlSession session) {
        this.session = Objects.requireNonNull(session);
    }

    @Override
    public <T> T connected(Function<Connection, T> action) {
        return action.apply(session.getConnection());
    }
}
