package io.huahill.jfoundry.infrastructure.persistence.jpa;

import jakarta.persistence.EntityManager;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/// {@link JpaEntityAccess} for runtimes that provide Jakarta Persistence 3.x, where the read and
/// query operations are declared on {@link EntityManager} itself.
public final class EntityManagerJpaEntityAccess implements JpaEntityAccess {

    private final EntityManager entityManager;

    public EntityManagerJpaEntityAccess(EntityManager entityManager) {
        this.entityManager = Objects.requireNonNull(entityManager, "EntityManager must not be null.");
    }

    @Override
    public <T> @Nullable T find(Class<T> entityType, Object id) {
        return entityManager.find(entityType, id);
    }

    @Override
    public int executeUpdate(String jpql, Map<String, Object> parameters) {
        return bind(entityManager.createQuery(jpql), parameters).executeUpdate();
    }

    @Override
    public int executeNativeUpdate(String sql, List<?> positionalParameters) {
        var query = entityManager.createNativeQuery(sql);
        for (int position = 0; position < positionalParameters.size(); position++) {
            query.setParameter(position + 1, positionalParameters.get(position));
        }
        return query.executeUpdate();
    }

    @Override
    public <T> List<T> list(String jpql, Class<T> resultType, Map<String, Object> parameters) {
        return bind(entityManager.createQuery(jpql, resultType), parameters).getResultList();
    }

    @Override
    public <T> List<T> list(String jpql, Class<T> resultType, Map<String, Object> parameters, int maxResults) {
        return bind(entityManager.createQuery(jpql, resultType), parameters)
                .setMaxResults(maxResults)
                .getResultList();
    }

    @Override
    public <T> @Nullable T single(String jpql, Class<T> resultType, Map<String, Object> parameters) {
        return bind(entityManager.createQuery(jpql, resultType), parameters).getSingleResult();
    }

    @Override
    public <T> @Nullable T first(String jpql, Class<T> resultType, Map<String, Object> parameters) {
        return bind(entityManager.createQuery(jpql, resultType), parameters)
                .getResultStream()
                .findFirst()
                .orElse(null);
    }

    private static <Q extends jakarta.persistence.Query> Q bind(Q query, Map<String, Object> parameters) {
        for (Map.Entry<String, Object> parameter : parameters.entrySet()) {
            query.setParameter(parameter.getKey(), parameter.getValue());
        }
        return query;
    }
}
