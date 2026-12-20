package io.huahill.jfoundry.infrastructure.jdbc;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/// SQL with positional bindings. SQL NULL is a valid parameter.
public record JdbcQuery(String sql, List<@Nullable Object> parameters) {
    public JdbcQuery {
        Objects.requireNonNull(sql);
        parameters = Collections.unmodifiableList(new ArrayList<>(parameters));
    }
}
