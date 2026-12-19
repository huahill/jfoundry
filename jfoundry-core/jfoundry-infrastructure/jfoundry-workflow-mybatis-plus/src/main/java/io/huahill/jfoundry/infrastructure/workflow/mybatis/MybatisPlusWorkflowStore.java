package io.huahill.jfoundry.infrastructure.workflow.mybatis;

import io.huahill.jfoundry.infrastructure.workflow.relational.RelationalWorkflowStore;
import org.apache.ibatis.session.SqlSession;

import java.sql.Connection;
import java.util.Objects;
import java.util.function.Function;

/// Uses the transaction-bound SqlSession. The application retains ownership of the session and connection.
public final class MybatisPlusWorkflowStore extends RelationalWorkflowStore {
    private final SqlSession session;

    public MybatisPlusWorkflowStore(SqlSession session, String prefix) {
        super(prefix);
        this.session = Objects.requireNonNull(session);
    }

    @Override
    protected <T> T connected(Function<Connection, T> action) {
        return action.apply(session.getConnection());
    }
}
