package io.huahill.jfoundry.infrastructure.inbox.jpa;

import jakarta.persistence.EntityManager;

import java.time.Instant;

/// Atomically claims a previously unseen Inbox message for a consumer.
/// <p>
/// Implementations must only reach the database through {@link JpaInboxClaimOperations} and the
/// write-side {@link EntityManager} methods. Calling {@code createNativeQuery} or {@code createQuery}
/// on the {@link EntityManager} directly compiles to a declaring type that native-image analysis
/// cannot resolve on Jakarta Persistence 4.0.
public interface JpaInboxClaimStrategy {

    boolean tryClaim(JpaInboxClaimOperations operations, EntityManager entityManager,
                     String messageId, String consumerName, String claimToken, Instant now);
}
