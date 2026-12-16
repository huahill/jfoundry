package io.huahill.jfoundry.infrastructure.inbox.jpa;

import java.util.List;
import org.jspecify.annotations.Nullable;

/// The persistence operations a {@link JpaInboxClaimStrategy} may use to claim a message.
/// <p>
/// This replaces the former {@code EntityManager} parameter. Jakarta Persistence 4.0 moved
/// {@code createNativeQuery} and {@code createQuery} from {@code EntityManager} to its
/// {@code EntityHandler} superinterface, so a strategy that calls them directly compiles to a
/// declaring type that native-image analysis cannot resolve on a 4.0 classpath.
/// <p>
/// A {@code null} parameter binds as SQL NULL.
public interface JpaInboxClaimOperations {

    int executeNativeUpdate(String sql, List<?> positionalParameters);

    <T> @Nullable T single(String jpql, Class<T> resultType, String parameterName, @Nullable Object parameterValue);
}
