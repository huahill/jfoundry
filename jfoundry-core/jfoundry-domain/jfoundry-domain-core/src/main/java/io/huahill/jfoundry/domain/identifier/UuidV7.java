package io.huahill.jfoundry.domain.identifier;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/// Generates monotonic RFC 9562 UUIDv7 identifiers.
///
/// Time-ordered UUIDv7 values preserve creation order under lexicographical sorting and improve
/// database B-tree primary-key locality compared with random UUIDv4 values. Each {@link Generator}
/// uses a 48-bit Unix epoch millisecond timestamp and a 12-bit monotonic sub-millisecond counter
/// (RFC 9562 Section 6.2 Method 1), guaranteeing strictly increasing identifiers even within the
/// same millisecond or across minor backward clock adjustments.
///
/// Do not use UUIDv7 for security tokens, bearer secrets, or lease fencing tokens where
/// unpredictability is required; continue using {@link UUID#randomUUID()} for those cases.
public final class UuidV7 {

    private static final Generator SYSTEM = withClock(Clock.systemUTC());

    private UuidV7() {
    }

    /// Generates a monotonic RFC 9562 UUIDv7 using {@link Clock#systemUTC()}.
    public static UUID generate() {
        return SYSTEM.next();
    }

    /// Generates a monotonic RFC 9562 UUIDv7 formatted as a lowercase 36-character string.
    public static String generateString() {
        return SYSTEM.nextString();
    }

    /// Creates an independent monotonic generator backed by the supplied {@link Clock}.
    public static Generator withClock(Clock clock) {
        return new Generator(Objects.requireNonNull(clock, "clock must not be null"));
    }

    /// Extracts the 48-bit Unix epoch millisecond timestamp embedded in a UUIDv7.
    ///
    /// @throws IllegalArgumentException if {@code uuid} is not version 7
    public static Instant extractTimestamp(UUID uuid) {
        Objects.requireNonNull(uuid, "uuid must not be null");
        if (uuid.version() != 7) {
            throw new IllegalArgumentException("Expected UUID version 7, got version " + uuid.version());
        }
        return Instant.ofEpochMilli(uuid.getMostSignificantBits() >>> 16);
    }

    /// Thread-safe monotonic RFC 9562 UUIDv7 generator bound to a {@link Clock}.
    public static final class Generator {

        private final Clock clock;
        private final Object lock = new Object();
        private long lastTimestampMs = -1L;
        private int lastSequence;

        private Generator(Clock clock) {
            this.clock = clock;
        }

        /// Generates the next strictly increasing UUIDv7.
        public UUID next() {
            long timestampMs;
            int sequence;
            synchronized (lock) {
                long nowMs = Math.max(0L, clock.millis());
                if (nowMs > lastTimestampMs) {
                    lastTimestampMs = nowMs;
                    lastSequence = ThreadLocalRandom.current().nextInt(1 << 11);
                } else {
                    lastSequence++;
                    if (lastSequence > 0x0FFF) {
                        lastTimestampMs++;
                        lastSequence = 0;
                    }
                }
                timestampMs = lastTimestampMs;
                sequence = lastSequence;
            }
            long msb = ((timestampMs & 0xFFFF_FFFF_FFFFL) << 16) | 0x7000L | (sequence & 0x0FFFL);
            long lsb = (ThreadLocalRandom.current().nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
            return new UUID(msb, lsb);
        }

        /// Generates the next strictly increasing UUIDv7 formatted as a lowercase 36-character string.
        public String nextString() {
            return next().toString();
        }
    }
}
