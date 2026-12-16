package io.huahill.jfoundry.infrastructure.inbox.jpa;

import io.huahill.jfoundry.application.inbox.InboxMessageStatus;
import jakarta.persistence.EntityManager;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/// Claims Inbox messages using PostgreSQL's conflict-safe insert syntax.
public final class PostgreSqlJpaInboxClaimStrategy implements JpaInboxClaimStrategy {

    private static final InstantUtcConverter UTC_CONVERTER = new InstantUtcConverter();

    @Override
    public boolean tryClaim(JpaInboxClaimOperations operations, EntityManager entityManager,
                            String messageId, String consumerName, String claimToken, Instant now) {
        LocalDateTime utcNow = UTC_CONVERTER.convertToDatabaseColumn(now).toLocalDateTime();
        return operations.executeNativeUpdate("""
                insert into jfoundry_inbox_message
                    (id, message_id, consumer_name, status, claimed_at, claim_token, created_at, updated_at)
                values (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
                on conflict (consumer_name, message_id) do nothing
                """, List.of(
                UUID.randomUUID().toString(),
                messageId,
                consumerName,
                InboxMessageStatus.PROCESSING.name(),
                utcNow,
                claimToken,
                utcNow,
                utcNow)) == 1;
    }
}
