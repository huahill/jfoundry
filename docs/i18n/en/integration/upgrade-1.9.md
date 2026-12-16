# Upgrade to 1.9.0

## Architecture annotations

Version 1.9.0 removes the 16 jfoundry architecture annotation aliases and the
`jfoundry-hexagonal`, `jfoundry-onion`, and `jfoundry-cqrs` artifacts without a deprecation release.
This is a backward-incompatible exception to the normal major-version policy, accepted because
there are few known consumers. Architecture annotations now come directly from jMolecules.

1. Replace `io.huahill.jfoundry.architecture.` with `org.jmolecules.architecture.` in Java imports
   and fully qualified annotations. Package tails, simple names, targets, retention, and CQRS
   attributes are unchanged.
2. Replace the removed dependencies with the corresponding native artifact:

| Removed artifact | Replacement |
|---|---|
| `io.github.huahill:jfoundry-hexagonal` | `org.jmolecules:jmolecules-hexagonal-architecture` |
| `io.github.huahill:jfoundry-onion` | `org.jmolecules:jmolecules-onion-architecture` |
| `io.github.huahill:jfoundry-cqrs` | `org.jmolecules:jmolecules-cqrs-architecture` |

The jfoundry BOM chain manages the replacement versions. Core modules already bring in the native
Onion annotations, so consumers need no extra Onion dependency when it is already available.
Hexagonal and CQRS remain explicit project choices. Unit annotations such as `@Hexagon`, `@Onion`,
and `@Module` remain native jMolecules annotations.

The public rule
`FrameworkModuleRules.framework_should_use_jmolecules_architecture_annotations_internally`
is removed because there are no wrapper annotations to keep out of framework internals. Remove
any explicit field reference. Existing rule entry points continue recognizing native annotations.

See [architecture styles](../framework/architecture-styles.md) and
[architecture rules](../framework/archunit-rules.md) for current usage.

## JPA Inbox claim strategy

Version 1.9.0 changes `JpaInboxClaimStrategy.tryClaim`. A `JpaInboxClaimOperations` parameter now
comes first, before the `EntityManager`:

```java
boolean tryClaim(JpaInboxClaimOperations operations, EntityManager entityManager,
                 String messageId, String consumerName, String claimToken, Instant now);
```

1. Add the `operations` parameter before `entityManager`.
2. Replace `entityManager.createNativeQuery(...)` with
   `operations.executeNativeUpdate(sql, positionalParameters)`.
3. Replace a `createQuery` lookup with
   `operations.single(jpql, resultType, parameterName, parameterValue)`.
4. Keep `entityManager.persist(...)` as it is.

This applies to every runtime. The built-in PostgreSQL and MySQL strategies already use the new
signature, so an application that relies on them needs no change.

## Quarkus JPA repositories

Version 1.9.0 moves the Quarkus line to 4.0.x, which provides Jakarta Persistence 4.0. This version
declares `find`, `createQuery`, and `createNativeQuery` on `EntityHandler` instead of `EntityManager`.
A Quarkus `JpaAggregateRepository` subclass must receive the CDI `JpaEntityAccess` bean and pass it to
the constructor that accepts `JpaEntityAccess`:

```java
@Singleton
public final class OrderRepository
        extends JpaAggregateRepository<Order, OrderId, OrderEntity, String> {

    public OrderRepository(EntityManager entityManager, JpaEntityAccess entityAccess) {
        super(entityManager, entityAccess, OrderEntity.class, new OrderMapper());
    }
}
```

A repository built with the `EntityManager`-only constructor still runs on the JVM, but Native Image
analysis cannot resolve those calls and the native build fails. Spring Boot and Helidon repository
assembly is unchanged.
