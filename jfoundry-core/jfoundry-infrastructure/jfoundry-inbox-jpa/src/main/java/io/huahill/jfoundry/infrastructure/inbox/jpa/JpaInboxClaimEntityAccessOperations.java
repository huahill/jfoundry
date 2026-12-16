package io.huahill.jfoundry.infrastructure.inbox.jpa;

import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaEntityAccess;

import java.util.Collections;
import java.util.List;
import org.jspecify.annotations.Nullable;

/// Adapts a {@link JpaEntityAccess} to the narrower {@link JpaInboxClaimOperations}.
final class JpaInboxClaimEntityAccessOperations implements JpaInboxClaimOperations {

    private final JpaEntityAccess entityAccess;

    JpaInboxClaimEntityAccessOperations(JpaEntityAccess entityAccess) {
        this.entityAccess = entityAccess;
    }

    @Override
    public int executeNativeUpdate(String sql, List<?> positionalParameters) {
        return entityAccess.executeNativeUpdate(sql, positionalParameters);
    }

    @Override
    public <T> @Nullable T single(String jpql, Class<T> resultType, String parameterName,
                                  @Nullable Object parameterValue) {
        // Collections.singletonMap accepts a null value, which binds as SQL NULL; Map.of rejects it.
        return entityAccess.single(jpql, resultType, Collections.singletonMap(parameterName, parameterValue));
    }
}
