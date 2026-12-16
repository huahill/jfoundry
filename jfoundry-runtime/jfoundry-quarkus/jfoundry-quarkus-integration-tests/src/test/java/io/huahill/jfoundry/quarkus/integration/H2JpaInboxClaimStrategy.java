package io.huahill.jfoundry.quarkus.integration;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import io.huahill.jfoundry.application.inbox.InboxMessageStatus;
import io.huahill.jfoundry.infrastructure.inbox.jpa.JpaInboxClaimOperations;
import io.huahill.jfoundry.infrastructure.inbox.jpa.JpaInboxClaimStrategy;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
class H2JpaInboxClaimStrategy implements JpaInboxClaimStrategy {

    @Override
    public boolean tryClaim(JpaInboxClaimOperations operations, EntityManager entityManager,
                            String messageId, String consumerName, String claimToken, Instant now) {
        String attemptedId = UUID.randomUUID().toString();
        LocalDateTime utcNow = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        operations.executeNativeUpdate("""
                merge into jfoundry_inbox_message
                    (id, message_id, consumer_name, status, claimed_at, claim_token, created_at, updated_at)
                key (consumer_name, message_id)
                values (coalesce((select id from jfoundry_inbox_message
                                  where consumer_name = ?3 and message_id = ?2), ?1), ?2, ?3, ?4, ?5, ?6, ?7, ?8)
                """, List.of(
                attemptedId,
                messageId,
                consumerName,
                InboxMessageStatus.PROCESSING.name(),
                utcNow,
                claimToken,
                utcNow,
                utcNow));
        return Long.valueOf(1L).equals(operations.single("""
                select count(e) from JpaInboxMessageEntity e where e.id = :attemptedId
                """, Long.class, "attemptedId", attemptedId));
    }
}
