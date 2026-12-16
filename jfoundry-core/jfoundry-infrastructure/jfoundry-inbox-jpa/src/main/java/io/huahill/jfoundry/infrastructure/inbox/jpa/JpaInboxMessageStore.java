package io.huahill.jfoundry.infrastructure.inbox.jpa;

import io.huahill.jfoundry.application.inbox.InboxClaim;
import io.huahill.jfoundry.application.inbox.InboxClaimSource;
import io.huahill.jfoundry.application.inbox.InboxMessageStatus;
import io.huahill.jfoundry.application.inbox.InboxMessageStore;
import io.huahill.jfoundry.infrastructure.persistence.jpa.EntityManagerJpaEntityAccess;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaEntityAccess;
import jakarta.persistence.EntityManager;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// Jakarta Persistence implementation of the Inbox persistence SPI.
public final class JpaInboxMessageStore implements InboxMessageStore {

    private final EntityManager entityManager;
    private final JpaEntityAccess entityAccess;
    private final JpaInboxClaimStrategy claimStrategy;

    /// Creates a store whose reads use {@link EntityManagerJpaEntityAccess}, which is compiled
    /// against Jakarta Persistence 3.x. See that class for the Jakarta Persistence 4.0 caveat.
    public JpaInboxMessageStore(EntityManager entityManager, JpaInboxClaimStrategy claimStrategy) {
        this(entityManager, new EntityManagerJpaEntityAccess(entityManager), claimStrategy);
    }

    /// Creates a store whose reads use the supplied {@link JpaEntityAccess}.
    public JpaInboxMessageStore(EntityManager entityManager, JpaEntityAccess entityAccess,
                                JpaInboxClaimStrategy claimStrategy) {
        this.entityManager = entityManager;
        this.entityAccess = entityAccess;
        this.claimStrategy = claimStrategy;
    }

    @Override
    public InboxClaim claim(String messageId, String consumerName, Instant now, Duration leaseDuration) {
        String claimToken = UUID.randomUUID().toString();
        int retried = entityAccess.executeUpdate("""
                update JpaInboxMessageEntity e
                   set e.status = :processing, e.claimedAt = :claimedAt, e.claimToken = :claimToken,
                       e.updatedAt = :updatedAt, e.errorMessage = null
                 where e.messageId = :messageId and e.consumerName = :consumerName and e.status = :failed
                """, Map.of(
                "processing", InboxMessageStatus.PROCESSING.name(),
                "claimedAt", now,
                "claimToken", claimToken,
                "updatedAt", now,
                "messageId", messageId,
                "consumerName", consumerName,
                "failed", InboxMessageStatus.FAILED.name()));
        entityManager.flush();
        entityManager.clear();
        if (retried == 1) {
            return InboxClaim.claimed(claimToken, InboxClaimSource.FAILED_RETRY);
        }
        int reclaimed = entityAccess.executeUpdate("""
                update JpaInboxMessageEntity e
                   set e.claimedAt = :claimedAt, e.claimToken = :claimToken, e.updatedAt = :updatedAt
                 where e.messageId = :messageId and e.consumerName = :consumerName and e.status = :processing
                   and e.claimedAt < :expiredBefore
                """, Map.of(
                "claimedAt", now,
                "claimToken", claimToken,
                "updatedAt", now,
                "messageId", messageId,
                "consumerName", consumerName,
                "processing", InboxMessageStatus.PROCESSING.name(),
                "expiredBefore", now.minus(leaseDuration)));
        entityManager.flush();
        entityManager.clear();
        if (reclaimed == 1) {
            return InboxClaim.claimed(claimToken, InboxClaimSource.EXPIRED_LEASE);
        }
        InboxMessageStatus status = statusOf(messageId, consumerName);
        if (status == InboxMessageStatus.PROCESSED) {
            return InboxClaim.duplicate();
        }
        if (status != null) {
            return InboxClaim.inProgress();
        }
        boolean claimed = claimStrategy.tryClaim(
                new JpaInboxClaimEntityAccessOperations(entityAccess), entityManager,
                messageId, consumerName, claimToken, now);
        entityManager.flush();
        entityManager.clear();
        return claimed ? InboxClaim.fresh(claimToken) : existingClaim(messageId, consumerName);
    }

    @Override
    public boolean markProcessed(String messageId, String consumerName, String claimToken, Instant now) {
        int updated = entityAccess.executeUpdate("""
                update JpaInboxMessageEntity e
                   set e.status = :processed, e.processedAt = :processedAt, e.updatedAt = :processedAt,
                       e.claimedAt = null, e.claimToken = null, e.errorMessage = null
                 where e.messageId = :messageId and e.consumerName = :consumerName and e.status = :processing
                   and e.claimToken = :claimToken
                """, Map.of(
                "processed", InboxMessageStatus.PROCESSED.name(),
                "processedAt", now,
                "messageId", messageId,
                "consumerName", consumerName,
                "processing", InboxMessageStatus.PROCESSING.name(),
                "claimToken", claimToken));
        entityManager.flush();
        entityManager.clear();
        return updated == 1;
    }

    @Override
    public boolean markFailed(String messageId, String consumerName, String claimToken,
                              String errorMessage, Instant now) {
        // errorMessage may be null, which Map.of rejects; null binds as SQL NULL.
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("failed", InboxMessageStatus.FAILED.name());
        parameters.put("updatedAt", now);
        parameters.put("errorMessage", errorMessage);
        parameters.put("messageId", messageId);
        parameters.put("consumerName", consumerName);
        parameters.put("processing", InboxMessageStatus.PROCESSING.name());
        parameters.put("claimToken", claimToken);
        int updated = entityAccess.executeUpdate("""
                update JpaInboxMessageEntity e
                   set e.status = :failed, e.updatedAt = :updatedAt, e.errorMessage = :errorMessage,
                       e.claimedAt = null, e.claimToken = null
                 where e.messageId = :messageId and e.consumerName = :consumerName and e.status = :processing
                   and e.claimToken = :claimToken
                """, parameters);
        entityManager.flush();
        entityManager.clear();
        return updated == 1;
    }

    private InboxClaim existingClaim(String messageId, String consumerName) {
        return statusOf(messageId, consumerName) == InboxMessageStatus.PROCESSED
                ? InboxClaim.duplicate() : InboxClaim.inProgress();
    }

    private @Nullable InboxMessageStatus statusOf(String messageId, String consumerName) {
        String status = entityAccess.first("""
                select e.status from JpaInboxMessageEntity e
                 where e.messageId = :messageId and e.consumerName = :consumerName
                """, String.class, Map.of(
                "messageId", messageId,
                "consumerName", consumerName));
        return status == null ? null : InboxMessageStatus.valueOf(status);
    }

}
