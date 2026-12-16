package io.huahill.jfoundry.infrastructure.persistence.jpa.quarkus;

import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaEntityAccess;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Produces;
import jakarta.persistence.EntityHandler;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/// {@link JpaEntityAccess} for Jakarta Persistence 4.0, where the read and query operations are
/// declared on {@link EntityHandler} instead of {@code EntityManager}.
/// <p>
/// This module compiles against the Jakarta Persistence API managed by the Quarkus platform BOM.
/// A single compiled {@code jakarta.persistence-api} is on its classpath, so these calls name
/// {@code EntityHandler} in the bytecode and native-image analysis resolves them. The same calls
/// in {@code jfoundry-persistence-jpa} are compiled against 3.x and name {@code EntityManager},
/// which the JVM resolves on 4.0 through the superinterface but native-image analysis does not.
@Dependent
public final class QuarkusJpaEntityAccessProducer {

    @Produces
    @DefaultBean
    JpaEntityAccess jpaEntityAccess(EntityManager entityManager) {
        // Quarkus registers the EntityManager bean without EntityHandler in its type closure, so the
        // injection point stays EntityManager while every call below goes through EntityHandler.
        return new EntityHandlerJpaEntityAccess(entityManager);
    }

    /// {@link JpaEntityAccess} over a Jakarta Persistence 4.0 {@link EntityHandler}.
    public static final class EntityHandlerJpaEntityAccess implements JpaEntityAccess {

        private final EntityHandler entityHandler;

        public EntityHandlerJpaEntityAccess(EntityHandler entityHandler) {
            this.entityHandler = Objects.requireNonNull(entityHandler, "EntityHandler must not be null.");
        }

        @Override
        public <T> @Nullable T find(Class<T> entityType, Object id) {
            return entityHandler.find(entityType, id);
        }

        @Override
        public int executeUpdate(String jpql, Map<String, Object> parameters) {
            return bind(entityHandler.createQuery(jpql), parameters).executeUpdate();
        }

        @Override
        public int executeNativeUpdate(String sql, List<?> positionalParameters) {
            Query query = entityHandler.createNativeQuery(sql);
            for (int position = 0; position < positionalParameters.size(); position++) {
                query.setParameter(position + 1, positionalParameters.get(position));
            }
            return query.executeUpdate();
        }

        @Override
        public <T> List<T> list(String jpql, Class<T> resultType, Map<String, Object> parameters) {
            return bind(entityHandler.createQuery(jpql, resultType), parameters).getResultList();
        }

        @Override
        public <T> List<T> list(String jpql, Class<T> resultType, Map<String, Object> parameters, int maxResults) {
            return bind(entityHandler.createQuery(jpql, resultType), parameters)
                    .setMaxResults(maxResults)
                    .getResultList();
        }

        @Override
        public <T> @Nullable T single(String jpql, Class<T> resultType, Map<String, Object> parameters) {
            return bind(entityHandler.createQuery(jpql, resultType), parameters).getSingleResult();
        }

        @Override
        public <T> @Nullable T first(String jpql, Class<T> resultType, Map<String, Object> parameters) {
            return bind(entityHandler.createQuery(jpql, resultType), parameters)
                    .getResultStream()
                    .findFirst()
                    .orElse(null);
        }

        private static <Q extends Query> Q bind(Q query, Map<String, Object> parameters) {
            for (Map.Entry<String, Object> parameter : parameters.entrySet()) {
                query.setParameter(parameter.getKey(), parameter.getValue());
            }
            return query;
        }
    }
}
