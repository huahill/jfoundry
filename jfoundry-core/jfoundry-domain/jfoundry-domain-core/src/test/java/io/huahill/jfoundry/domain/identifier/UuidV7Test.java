package io.huahill.jfoundry.domain.identifier;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UuidV7Test {

    @Test
    void generatesValidRfc9562UuidV7WithEmbeddedTimestamp() {
        var instant = Instant.parse("2026-06-01T12:34:56.789Z");
        var generator = UuidV7.withClock(Clock.fixed(instant, ZoneOffset.UTC));

        UUID id = generator.next();

        assertEquals(7, id.version());
        assertEquals(2, id.variant());
        assertEquals(instant, UuidV7.extractTimestamp(id));
        assertEquals(36, id.toString().length());
    }

    @Test
    void remainsStrictlyMonotonicWithinSameMillisecondAndAcrossSequenceRollover() {
        var instant = Instant.parse("2026-06-01T12:00:00Z");
        var generator = UuidV7.withClock(Clock.fixed(instant, ZoneOffset.UTC));

        String previous = "";
        for (int i = 0; i < 5_000; i++) {
            String current = generator.nextString();
            assertTrue(current.compareTo(previous) > 0,
                    "Expected strictly increasing UUIDv7 at index " + i + ": " + previous + " < " + current);
            previous = current;
        }
    }

    @Test
    void remainsStrictlyMonotonicAcrossBackwardClockAdjustment() {
        var currentInstant = new AtomicReference<>(Instant.parse("2026-06-01T12:00:10Z"));
        var mutableClock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return currentInstant.get();
            }
        };
        var generator = UuidV7.withClock(mutableClock);

        String beforeJump = generator.nextString();
        currentInstant.set(Instant.parse("2026-06-01T12:00:05Z"));
        String afterJump = generator.nextString();

        assertTrue(afterJump.compareTo(beforeJump) > 0);
    }

    @Test
    void systemGeneratorProducesUniqueValidIdsUnderConcurrency() throws Exception {
        int threads = 8;
        int perThread = 500;
        var ids = new HashSet<String>(threads * perThread);
        try (var executor = Executors.newFixedThreadPool(threads)) {
            var tasks = java.util.stream.IntStream.range(0, threads)
                    .<Callable<java.util.List<UUID>>>mapToObj(ignored -> () -> java.util.stream.IntStream.range(0, perThread)
                            .mapToObj(i -> UuidV7.generate())
                            .toList())
                    .toList();
            for (var future : executor.invokeAll(tasks)) {
                for (UUID uuid : future.get()) {
                    assertEquals(7, uuid.version());
                    assertEquals(2, uuid.variant());
                    assertTrue(ids.add(uuid.toString()), "Duplicate UUIDv7 generated: " + uuid);
                }
            }
        }
        assertEquals(threads * perThread, ids.size());
    }

    @Test
    void extractTimestampRejectsNonV7Uuids() {
        assertThrows(IllegalArgumentException.class, () -> UuidV7.extractTimestamp(UUID.randomUUID()));
    }
}
