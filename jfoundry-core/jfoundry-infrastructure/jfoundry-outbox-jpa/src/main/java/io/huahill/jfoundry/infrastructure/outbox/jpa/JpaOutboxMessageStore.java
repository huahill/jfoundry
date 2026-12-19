package io.huahill.jfoundry.infrastructure.outbox.jpa;

import io.huahill.jfoundry.application.outbox.BackoffStrategy;
import io.huahill.jfoundry.application.outbox.OutboxDelivery;
import io.huahill.jfoundry.application.outbox.OutboxMessage;
import io.huahill.jfoundry.application.outbox.OutboxMessageStatus;
import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.infrastructure.persistence.jpa.EntityManagerJpaEntityAccess;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaEntityAccess;
import jakarta.persistence.EntityManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/// Jakarta Persistence implementation of the Outbox persistence SPI.
public final class JpaOutboxMessageStore implements OutboxMessageStore {

    private final EntityManager entityManager;
    private final JpaEntityAccess entityAccess;

    /// Creates a store whose reads use {@link EntityManagerJpaEntityAccess}, which is compiled
    /// against Jakarta Persistence 3.x. See that class for the Jakarta Persistence 4.0 caveat.
    public JpaOutboxMessageStore(EntityManager entityManager) {
        this(entityManager, new EntityManagerJpaEntityAccess(entityManager));
    }

    /// Creates a store whose reads use the supplied {@link JpaEntityAccess}.
    public JpaOutboxMessageStore(EntityManager entityManager, JpaEntityAccess entityAccess) {
        this.entityManager = entityManager;
        this.entityAccess = entityAccess;
    }

    @Override
    public void append(OutboxMessage entry) {
        entityManager.persist(JpaOutboxMessageEntity.fromMessage(entry));
    }

    @Override
    public void markAsPublished(String eventId, String claimToken) {
        if (claimToken == null || claimToken.isBlank()) return;
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("published", OutboxMessageStatus.PUBLISHED.name());
        parameters.put("publishedAt", Instant.now());
        parameters.put("eventId", eventId);
        parameters.put("dispatching", OutboxMessageStatus.DISPATCHING.name());
        parameters.put("claimToken", claimToken);
        entityAccess.executeUpdate("""
                update JpaOutboxMessageEntity e
                   set e.status = :published, e.lastAttemptAt = :publishedAt, e.updatedAt = :publishedAt,
                       e.claimedAt = null, e.claimedBy = null, e.claimToken = null
                 where e.eventId = :eventId and e.status = :dispatching and e.claimToken = :claimToken
                """, parameters);
        entityManager.clear();
    }

    @Override
    public void markAsFailed(String eventId, String claimToken,
                             String errorMessage, int maxRetries, BackoffStrategy backoff) {
        if (claimToken == null || claimToken.isBlank()) return;
        JpaOutboxMessageEntity entity = entityAccess.find(JpaOutboxMessageEntity.class, eventId);
        if (entity == null || !OutboxMessageStatus.DISPATCHING.name().equals(entity.getStatus())
                || !claimToken.equals(entity.toMessage().getClaimToken())) {
            return;
        }
        OutboxMessage message = entity.toMessage();
        message.markFailed(errorMessage, maxRetries, backoff);
        // errorMessage and nextRetryAt may be null, which Map.of rejects; null binds as SQL NULL.
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("status", message.getStatus().name());
        parameters.put("retryCount", message.getRetryCount());
        parameters.put("errorMessage", message.getErrorMessage());
        parameters.put("lastAttemptAt", message.getLastAttemptAt());
        parameters.put("nextRetryAt", message.getNextRetryAt());
        parameters.put("updatedAt", message.getUpdatedAt());
        parameters.put("eventId", eventId);
        parameters.put("dispatching", OutboxMessageStatus.DISPATCHING.name());
        parameters.put("claimToken", claimToken);
        entityAccess.executeUpdate("""
                update JpaOutboxMessageEntity e
                   set e.status = :status, e.retryCount = :retryCount, e.errorMessage = :errorMessage,
                       e.lastAttemptAt = :lastAttemptAt, e.nextRetryAt = :nextRetryAt,
                       e.updatedAt = :updatedAt, e.claimedAt = null, e.claimedBy = null, e.claimToken = null
                 where e.eventId = :eventId and e.status = :dispatching and e.claimToken = :claimToken
                """, parameters);
        entityManager.clear();
    }

    @Override
    public List<OutboxDelivery> deliveries(java.util.Collection<String> eventIds) {
        if (eventIds.isEmpty()) return List.of();
        return entityAccess.list("select e from JpaOutboxMessageEntity e where e.eventId in :ids",
                        JpaOutboxMessageEntity.class, Map.of("ids", eventIds))
                .stream().map(JpaOutboxMessageEntity::toMessage).map(OutboxDelivery::from).toList();
    }

    @Override
    public void reactivate(String eventId) {
        JpaOutboxMessageEntity entity = entityAccess.find(JpaOutboxMessageEntity.class, eventId);
        if (entity == null) {
            return;
        }
        OutboxMessage message = entity.toMessage();
        message.reactivate();
        entityAccess.executeUpdate("""
                update JpaOutboxMessageEntity e
                   set e.status = :pending, e.retryCount = 0, e.nextRetryAt = :now, e.errorMessage = null,
                       e.updatedAt = :now, e.claimedAt = null, e.claimedBy = null, e.claimToken = null
                 where e.eventId = :id and e.status = :dead and e.updatedAt = :previous
                """, Map.of("pending", message.getStatus().name(), "now", message.getUpdatedAt(),
                "id", eventId, "dead", OutboxMessageStatus.DEAD_LETTERED.name(),
                "previous", entity.toMessage().getUpdatedAt()));
        entityManager.detach(entity);
    }

    @Override
    public List<OutboxMessage> claimDispatchable(int limit, String claimerId) {
        requirePositive(limit, "limit");
        requireText(claimerId, "claimerId");
        String claimToken = UUID.randomUUID().toString();
        Instant eligibilityTime = Instant.now();
        List<OutboxMessage> claimed = new ArrayList<>(limit);
        Set<String> attemptedEventIds = new HashSet<>();

        while (claimed.size() < limit) {
            int remaining = limit - claimed.size();
            List<OutboxMessage> candidates = dispatchableQuery(eligibilityTime, attemptedEventIds, remaining);
            entityManager.clear();
            if (candidates.isEmpty()) {
                break;
            }
            for (OutboxMessage candidate : candidates) {
                attemptedEventIds.add(candidate.getEventId());
                Instant claimedAt = Instant.now();
                int updated = entityAccess.executeUpdate("""
                        update JpaOutboxMessageEntity e
                           set e.status = :dispatching, e.claimedAt = :claimedAt,
                               e.claimedBy = :claimerId, e.claimToken = :claimToken
                         where e.eventId = :eventId and e.status = :candidateStatus
                        """, Map.of(
                        "dispatching", OutboxMessageStatus.DISPATCHING.name(),
                        "claimedAt", claimedAt,
                        "claimerId", claimerId,
                        "claimToken", claimToken,
                        "eventId", candidate.getEventId(),
                        "candidateStatus", candidate.getStatus().name()));
                entityManager.clear();
                if (updated == 1) {
                    candidate.setStatus(OutboxMessageStatus.DISPATCHING);
                    candidate.setClaimedAt(claimedAt);
                    candidate.setClaimedBy(claimerId);
                    candidate.setClaimToken(claimToken);
                    claimed.add(candidate);
                }
            }
        }
        return claimed;
    }

    @Override
    public int recoverStuckDispatching(Instant cutoff) {
        if (cutoff == null) {
            throw new IllegalArgumentException("cutoff must not be null");
        }
        int recovered = entityAccess.executeUpdate("""
                update JpaOutboxMessageEntity e
                   set e.status = :pending, e.claimedAt = null, e.claimedBy = null, e.claimToken = null
                 where e.status = :dispatching and e.claimedAt < :cutoff
                """, Map.of(
                "pending", OutboxMessageStatus.PENDING.name(),
                "dispatching", OutboxMessageStatus.DISPATCHING.name(),
                "cutoff", cutoff));
        entityManager.clear();
        return recovered;
    }

    @Override
    public int deleteByStatusAndOccurredAtBefore(OutboxMessageStatus status, Instant cutoff, int batchSize) {
        if (status == null) {
            throw new IllegalArgumentException("status must not be null");
        }
        if (status != OutboxMessageStatus.PUBLISHED && status != OutboxMessageStatus.DEAD_LETTERED) {
            throw new IllegalArgumentException("status must be terminal: " + status);
        }
        if (cutoff == null) {
            throw new IllegalArgumentException("cutoff must not be null");
        }
        requirePositive(batchSize, "batchSize");
        int deleted = 0;
        while (true) {
            List<String> ids = entityAccess.list("""
                    select e.eventId from JpaOutboxMessageEntity e
                     where e.status = :status and e.occurredAt < :cutoff
                     order by e.occurredAt asc, e.eventId asc
                    """, String.class, Map.of(
                    "status", status.name(),
                    "cutoff", cutoff), batchSize);
            if (ids.isEmpty()) {
                return deleted;
            }
            int removed = entityAccess.executeUpdate("""
                    delete from JpaOutboxMessageEntity e
                     where e.eventId in :ids and e.status = :status and e.occurredAt < :cutoff
                    """, Map.of(
                    "ids", ids,
                    "status", status.name(),
                    "cutoff", cutoff));
            entityManager.clear();
            deleted += removed;
        }
    }

    private List<OutboxMessage> dispatchableQuery(
            Instant now, Set<String> excludedEventIds, int maxResults) {
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("pending", OutboxMessageStatus.PENDING.name());
        parameters.put("failed", OutboxMessageStatus.FAILED.name());
        parameters.put("now", now);
        String query = """
                select e from JpaOutboxMessageEntity e
                 where (e.status = :pending or e.status = :failed)
                   and (e.nextRetryAt is null or e.nextRetryAt <= :now)
                """ + (excludedEventIds.isEmpty() ? "" : " and e.eventId not in :excludedEventIds") + """
                 order by e.occurredAt asc, e.eventId asc
                """;
        if (!excludedEventIds.isEmpty()) {
            parameters.put("excludedEventIds", excludedEventIds);
        }
        return entityAccess.list(query, JpaOutboxMessageEntity.class, parameters, maxResults).stream()
                .map(JpaOutboxMessageEntity::toMessage)
                .toList();
    }

    private static void requirePositive(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive: " + value);
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
