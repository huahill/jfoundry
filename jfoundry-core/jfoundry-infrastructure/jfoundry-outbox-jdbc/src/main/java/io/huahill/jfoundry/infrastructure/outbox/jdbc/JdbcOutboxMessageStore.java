package io.huahill.jfoundry.infrastructure.outbox.jdbc;

import io.huahill.jfoundry.application.messaging.MessagePropagation;
import io.huahill.jfoundry.application.outbox.BackoffStrategy;
import io.huahill.jfoundry.application.outbox.OutboxDelivery;
import io.huahill.jfoundry.application.outbox.OutboxMessage;
import io.huahill.jfoundry.application.outbox.OutboxMessageStatus;
import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import io.huahill.jfoundry.infrastructure.schema.SchemaContractProvider;
import io.huahill.jfoundry.infrastructure.schema.SchemaDefinition;
import org.jspecify.annotations.Nullable;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static io.huahill.jfoundry.infrastructure.jdbc.JdbcStatements.timestamp;

public final class JdbcOutboxMessageStore implements OutboxMessageStore, SchemaContractProvider {
    public static final String LOGICAL_TABLE = "outbox_message";
    private static final String DUE = " AND (next_retry_at IS NULL OR next_retry_at <= ?)";
    private final JdbcConnectionAccess access;
    private final String tablePrefix;
    private final String table;

    public JdbcOutboxMessageStore(JdbcConnectionAccess access) {
        this(access, TablePrefix.DEFAULT);
    }

    public JdbcOutboxMessageStore(JdbcConnectionAccess access, String tablePrefix) {
        this.access = Objects.requireNonNull(access, "access must not be null");
        this.tablePrefix = TablePrefix.validate(tablePrefix);
        this.table = TablePrefix.table(this.tablePrefix, LOGICAL_TABLE);
    }

    /// Returns the configured SQL table prefix.
    @Override
    public String tablePrefix() {
        return tablePrefix;
    }

    @Override
    public SchemaDefinition schemaDefinition() {
        return OutboxSchemaContract.definition();
    }

    /// Returns the resolved physical Outbox table name.
    public String tableName() {
        return table;
    }

    @Override
    public void append(OutboxMessage entry) {
        var propagation = entry.getPropagation().entries();
        access.execute(sql -> sql.write("""
                INSERT INTO %s (event_id, topic, payload_key, payload_type, payload_json, traceparent, tracestate,
                    aggregate_type, aggregate_id, aggregate_version, status, retry_count, error_message, occurred_at,
                    last_attempt_at, next_retry_at, created_at, updated_at, claimed_at, claimed_by, claim_token)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.formatted(table), entry.getEventId(), entry.getTopic(), entry.getPayloadKey(), entry.getPayloadType(),
                entry.getPayloadJson(), propagation.get("traceparent"), propagation.get("tracestate"),
                entry.getAggregateType(), entry.getAggregateId(), entry.getAggregateVersion(), entry.getStatus(),
                entry.getRetryCount(), entry.getErrorMessage(), entry.getOccurredAt(), entry.getLastAttemptAt(),
                entry.getNextRetryAt(), entry.getCreatedAt(), entry.getUpdatedAt(), entry.getClaimedAt(),
                entry.getClaimedBy(), entry.getClaimToken()));
    }

    private static OutboxMessage read(ResultSet row) throws SQLException {
        var entry = new OutboxMessage();
        entry.setEventId(row.getString("event_id"));
        entry.setTopic(row.getString("topic"));
        entry.setPayloadKey(row.getString("payload_key"));
        entry.setPayloadType(row.getString("payload_type"));
        entry.setPayloadJson(row.getString("payload_json"));
        var propagation = new LinkedHashMap<String, String>();
        for (String key : List.of("traceparent", "tracestate")) {
            var value = row.getString(key);
            if (value != null) propagation.put(key, value);
        }
        entry.setPropagation(MessagePropagation.from(propagation));
        entry.setAggregateType(row.getString("aggregate_type"));
        entry.setAggregateId(row.getString("aggregate_id"));
        entry.setAggregateVersion(row.getObject("aggregate_version", Long.class));
        entry.setStatus(OutboxMessageStatus.valueOf(row.getString("status")));
        entry.setRetryCount(row.getInt("retry_count"));
        entry.setErrorMessage(row.getString("error_message"));
        entry.setOccurredAt(timestamp(row, "occurred_at"));
        entry.setLastAttemptAt(timestamp(row, "last_attempt_at"));
        entry.setNextRetryAt(timestamp(row, "next_retry_at"));
        entry.setCreatedAt(timestamp(row, "created_at"));
        entry.setUpdatedAt(timestamp(row, "updated_at"));
        entry.setClaimedAt(timestamp(row, "claimed_at"));
        entry.setClaimedBy(row.getString("claimed_by"));
        entry.setClaimToken(row.getString("claim_token"));
        return entry;
    }

    @Override
    public List<OutboxDelivery> deliveries(Collection<String> eventIds) {
        if (eventIds.isEmpty()) return List.of();
        String params = String.join(",", Collections.nCopies(eventIds.size(), "?"));
        return access.execute(sql -> sql.query("SELECT event_id, topic, payload_key, status, retry_count FROM "
                + table + " WHERE event_id IN (" + params + ")", row -> new OutboxDelivery(
                row.getString(1), row.getString(2), row.getString(3), OutboxMessageStatus.valueOf(row.getString(4)),
                row.getInt(5)), eventIds.toArray()));
    }

    @Override
    public void markAsPublished(String eventId, @Nullable String claimToken) {
        if (claimToken == null || claimToken.isBlank()) return;
        Instant now = Instant.now();
        access.execute(sql -> sql.write("""
                UPDATE %s SET status = 'PUBLISHED', last_attempt_at = ?, updated_at = ?,
                    claimed_at = NULL, claimed_by = NULL, claim_token = NULL
                 WHERE event_id = ? AND status = 'DISPATCHING' AND claim_token = ?
                """.formatted(table), now, now, eventId, claimToken));
    }

    @Override
    public void markAsFailed(String eventId, @Nullable String claimToken, @Nullable String errorMessage,
                             int maxRetries, BackoffStrategy backoff) {
        if (claimToken == null || claimToken.isBlank()) return;
        access.execute(sql -> {
            var rows = sql.query("SELECT * FROM " + table
                    + " WHERE event_id = ? AND status = 'DISPATCHING' AND claim_token = ?",
                    JdbcOutboxMessageStore::read, eventId, claimToken);
            if (rows.isEmpty()) return 0;
            var entry = rows.getFirst();
            entry.markFailed(errorMessage, maxRetries, backoff);
            return sql.write("""
                    UPDATE %s SET status = ?, retry_count = ?, error_message = ?, last_attempt_at = ?,
                        next_retry_at = ?, updated_at = ?, claimed_at = NULL, claimed_by = NULL, claim_token = NULL
                     WHERE event_id = ? AND status = 'DISPATCHING' AND claim_token = ?
                    """.formatted(table), entry.getStatus(), entry.getRetryCount(), entry.getErrorMessage(),
                    entry.getLastAttemptAt(), entry.getNextRetryAt(), entry.getUpdatedAt(), eventId, claimToken);
        });
    }

    @Override
    public void reactivate(String eventId) {
        access.execute(sql -> {
            var rows = sql.query("SELECT * FROM " + table + " WHERE event_id = ?", JdbcOutboxMessageStore::read, eventId);
            if (rows.isEmpty()) return 0;
            var entry = rows.getFirst();
            var previous = entry.getUpdatedAt();
            entry.reactivate();
            return sql.write("""
                    UPDATE %s SET status = 'PENDING', retry_count = 0, next_retry_at = ?, error_message = NULL,
                        updated_at = ?, claimed_at = NULL, claimed_by = NULL, claim_token = NULL
                     WHERE event_id = ? AND status = 'DEAD_LETTERED' AND updated_at = ?
                    """.formatted(table), entry.getNextRetryAt(), entry.getUpdatedAt(), eventId, previous);
        });
    }

    @Override
    public List<OutboxMessage> claimDispatchable(int limit, String claimerId) {
        if (limit <= 0) throw new IllegalArgumentException("limit must be positive: " + limit);
        if (claimerId == null || claimerId.isBlank()) throw new IllegalArgumentException("claimerId must not be blank");
        return access.execute(sql -> {
            var claimed = new ArrayList<OutboxMessage>();
            String token = UUID.randomUUID().toString();
            Instant now = Instant.now();
            String select = "SELECT * FROM " + table + " WHERE status IN ('PENDING', 'FAILED')" + DUE;
            String order = " ORDER BY occurred_at, event_id";
            OutboxMessage last = null;
            while (claimed.size() < limit) {
                int remaining = limit - claimed.size();
                // Always advance past lost CAS races, even under repeatable-read snapshots.
                // Avoid FOR UPDATE SKIP LOCKED on the multi-status ORDER BY scan because MySQL locks
                // every row examined before filesort + LIMIT, which can starve concurrent claimers.
                var page = last == null
                        ? sql.queryLimited(select + order, remaining, JdbcOutboxMessageStore::read, now)
                        : sql.queryLimited(
                                select + " AND (occurred_at > ? OR (occurred_at = ? AND event_id > ?))" + order,
                                remaining, JdbcOutboxMessageStore::read, now, last.getOccurredAt(),
                                last.getOccurredAt(), last.getEventId());
                if (page.isEmpty()) break;
                String placeholders = String.join(",", Collections.nCopies(page.size(), "?"));
                var args = new ArrayList<Object>(page.size() + 4);
                args.add(now);
                args.add(claimerId);
                args.add(token);
                for (var entry : page) args.add(entry.getEventId());
                args.add(now);
                int updated = sql.write("UPDATE " + table
                        + " SET status = 'DISPATCHING', claimed_at = ?, claimed_by = ?, claim_token = ?"
                        + " WHERE event_id IN (" + placeholders + ") AND status IN ('PENDING', 'FAILED')" + DUE,
                        args.toArray());
                if (updated == page.size()) {
                    for (var entry : page) {
                        markClaimed(entry, now, claimerId, token);
                        claimed.add(entry);
                    }
                } else if (updated > 0) {
                    var wonIds = new HashSet<>(sql.query(
                            "SELECT event_id FROM " + table + " WHERE claim_token = ?",
                            row -> row.getString(1), token));
                    for (var entry : page) {
                        if (wonIds.contains(entry.getEventId())) {
                            markClaimed(entry, now, claimerId, token);
                            claimed.add(entry);
                        }
                    }
                }
                last = page.getLast();
                if (page.size() < remaining) break;
            }
            return claimed;
        });
    }

    private static void markClaimed(OutboxMessage entry, Instant now, String claimerId, String token) {
        entry.setStatus(OutboxMessageStatus.DISPATCHING);
        entry.setClaimedAt(now);
        entry.setClaimedBy(claimerId);
        entry.setClaimToken(token);
    }

    @Override
    public int recoverStuckDispatching(Instant cutoff) {
        if (cutoff == null) throw new IllegalArgumentException("cutoff must not be null");
        return access.execute(sql -> sql.write("""
                UPDATE %s SET status = 'PENDING', claimed_at = NULL, claimed_by = NULL, claim_token = NULL
                 WHERE status = 'DISPATCHING' AND claimed_at < ?
                """.formatted(table), cutoff));
    }

    @Override
    public int deleteByStatusAndOccurredAtBefore(OutboxMessageStatus status, Instant cutoff, int batchSize) {
        validateDeleteArgs(status, cutoff, batchSize);
        return access.execute(sql -> deleteTerminal(sql, status, cutoff, batchSize, Integer.MAX_VALUE));
    }

    @Override
    public int deleteBatchByStatusAndOccurredAtBefore(OutboxMessageStatus status, Instant cutoff, int batchSize) {
        validateDeleteArgs(status, cutoff, batchSize);
        return access.execute(sql -> deleteTerminal(sql, status, cutoff, batchSize, batchSize));
    }

    private static void validateDeleteArgs(OutboxMessageStatus status, Instant cutoff, int batchSize) {
        if (status == null) throw new IllegalArgumentException("status must not be null");
        if (status != OutboxMessageStatus.PUBLISHED && status != OutboxMessageStatus.DEAD_LETTERED) {
            throw new IllegalArgumentException("status must be terminal: " + status);
        }
        if (cutoff == null) throw new IllegalArgumentException("cutoff must not be null");
        if (batchSize <= 0) throw new IllegalArgumentException("batchSize must be positive: " + batchSize);
    }

    private int deleteTerminal(io.huahill.jfoundry.infrastructure.jdbc.JdbcStatements sql,
                               OutboxMessageStatus status, Instant cutoff, int batchSize, int maxDeleted)
            throws SQLException {
        int total = 0;
        String filter = " WHERE status = ? AND occurred_at < ?";
        String select = "SELECT event_id FROM " + table + filter;
        String order = " ORDER BY event_id";
        String after = null;
        while (total < maxDeleted) {
            int remaining = Math.min(batchSize, maxDeleted - total);
            var ids = after == null
                    ? sql.queryLimited(select + order, remaining, row -> row.getString(1), status, cutoff)
                    : sql.queryLimited(select + " AND event_id > ?" + order, remaining,
                            row -> row.getString(1), status, cutoff, after);
            if (ids.isEmpty()) return total;
            String params = String.join(",", Collections.nCopies(ids.size(), "?"));
            var args = new ArrayList<Object>(List.of(status, cutoff));
            args.addAll(ids);
            total += sql.write("DELETE FROM " + table + filter + " AND event_id IN (" + params + ")", args.toArray());
            if (ids.size() < remaining) return total;
            after = ids.getLast();
        }
        return total;
    }
}
