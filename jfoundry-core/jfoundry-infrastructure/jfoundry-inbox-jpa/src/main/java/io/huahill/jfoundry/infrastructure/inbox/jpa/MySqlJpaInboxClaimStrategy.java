package io.huahill.jfoundry.infrastructure.inbox.jpa;

import io.huahill.jfoundry.application.inbox.InboxMessageStatus;
import jakarta.persistence.EntityManager;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/// Claims Inbox messages using MySQL's duplicate-tolerant insert syntax.
public final class MySqlJpaInboxClaimStrategy implements JpaInboxClaimStrategy {

    private static final InstantUtcConverter UTC_CONVERTER = new InstantUtcConverter();

    @Override
    public boolean tryClaim(JpaInboxClaimOperations operations, EntityManager entityManager,
                            String messageId, String consumerName, String claimToken, Instant now) {
        LocalDateTime utcNow = UTC_CONVERTER.convertToDatabaseColumn(now).toLocalDateTime();
        String attemptedId = UUID.randomUUID().toString();
        operations.executeNativeUpdate("""
                insert into jfoundry_inbox_message
                    (id, message_id, consumer_name, status, claimed_at, claim_token, created_at, updated_at)
                values (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
                on duplicate key update id = id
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
                select count(e) from JpaInboxMessageEntity e where e.id = :generatedId
                """, Long.class, "generatedId", attemptedId));
    }
}
