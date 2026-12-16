package io.huahill.jfoundry.infrastructure.persistence.jpa;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/// Read and query operations over one Jakarta Persistence entity manager.
/// <p>
/// Jakarta Persistence 4.0 moved {@code find}, {@code createQuery}, and {@code createNativeQuery}
/// from {@code EntityManager} to its new {@code EntityHandler} superinterface. A call compiled
/// against 3.x names {@code EntityManager} as the declaring type and native-image analysis
/// cannot resolve it on a 4.0 classpath, even though the JVM resolves it through the
/// superinterface. Infrastructure adapters therefore call these operations through this port so
/// each runtime can supply an implementation compiled against the Persistence API it runs on.
/// Write-side operations ({@code persist}, {@code remove}, {@code flush}, {@code clear}) did not
/// move and stay on {@code EntityManager}.
/// <p>
/// Parameter maps may contain {@code null} values, which bind as SQL NULL. A caller that needs
/// them must use a map implementation that accepts {@code null} values, such as
/// {@link java.util.HashMap}.
public interface JpaEntityAccess {

    <T> @Nullable T find(Class<T> entityType, Object id);

    int executeUpdate(String jpql, Map<String, Object> parameters);

    int executeNativeUpdate(String sql, List<?> positionalParameters);

    <T> List<T> list(String jpql, Class<T> resultType, Map<String, Object> parameters);

    <T> List<T> list(String jpql, Class<T> resultType, Map<String, Object> parameters, int maxResults);

    <T> @Nullable T single(String jpql, Class<T> resultType, Map<String, Object> parameters);

    <T> @Nullable T first(String jpql, Class<T> resultType, Map<String, Object> parameters);
}
