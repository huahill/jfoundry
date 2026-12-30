package io.huahill.jfoundry.application.idempotency;

import org.jspecify.annotations.Nullable;

import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/// Deterministic fingerprint of a command's semantic payload used to detect key reuse with different inputs.
public record CommandFingerprint(String value) {

    public static final int MAX_LENGTH = 128;

    public CommandFingerprint {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Command fingerprint must not be null or blank");
        }
        if (value.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("Command fingerprint length must not exceed " + MAX_LENGTH);
        }
    }

    /// Wraps an already computed fingerprint value.
    public static CommandFingerprint of(String value) {
        return new CommandFingerprint(value);
    }

    /// Computes a canonical length-prefixed SHA-256 hex digest over ordered command parts.
    ///
    /// Length-prefix framing prevents delimiter collisions between values such as
    /// {@code ("a", "bc")} and {@code ("ab", "c")} and distinguishes {@code null} from empty strings.
    public static CommandFingerprint sha256(@Nullable Object... parts) {
        Objects.requireNonNull(parts, "parts must not be null");
        MessageDigest digest = newSha256();
        writeInt(digest, parts.length);
        for (Object part : parts) {
            writeCanonical(digest, part);
        }
        return new CommandFingerprint(HexFormat.of().formatHex(digest.digest()));
    }

    /// Computes a canonical SHA-256 hex digest over named fields sorted lexicographically by key.
    public static CommandFingerprint sha256(Map<String, ?> namedFields) {
        Objects.requireNonNull(namedFields, "namedFields must not be null");
        MessageDigest digest = newSha256();
        writeMap(digest, namedFields);
        return new CommandFingerprint(HexFormat.of().formatHex(digest.digest()));
    }

    /// Returns whether this fingerprint equals the supplied fingerprint.
    public boolean matches(CommandFingerprint other) {
        Objects.requireNonNull(other, "other must not be null");
        return MessageDigest.isEqual(
                value.getBytes(StandardCharsets.UTF_8),
                other.value.getBytes(StandardCharsets.UTF_8));
    }

    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 MessageDigest is required by the Java platform", impossible);
        }
    }

    private static void writeCanonical(MessageDigest digest, @Nullable Object value) {
        if (value == null) {
            digest.update((byte) 'N');
            digest.update((byte) ';');
            return;
        }
        if (value instanceof Map<?, ?> map) {
            writeMap(digest, map);
            return;
        }
        if (value instanceof Collection<?> collection) {
            digest.update((byte) 'L');
            writeInt(digest, collection.size());
            for (Object element : collection) {
                writeCanonical(digest, element);
            }
            digest.update((byte) ';');
            return;
        }
        if (value.getClass().isArray()) {
            int length = Array.getLength(value);
            digest.update((byte) 'A');
            writeInt(digest, length);
            for (int i = 0; i < length; i++) {
                writeCanonical(digest, Array.get(value, i));
            }
            digest.update((byte) ';');
            return;
        }
        String canonical = switch (value) {
            case Enum<?> enumValue -> enumValue.name();
            case BigDecimal decimal -> normalizeDecimal(decimal);
            default -> value.toString();
        };
        byte[] bytes = canonical.getBytes(StandardCharsets.UTF_8);
        digest.update((byte) 'V');
        writeInt(digest, bytes.length);
        digest.update((byte) ':');
        digest.update(bytes);
        digest.update((byte) ';');
    }

    private static void writeMap(MessageDigest digest, Map<?, ?> map) {
        TreeMap<String, Object> sorted = new TreeMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() == null) {
                throw new IllegalArgumentException("Fingerprint map keys must not be null");
            }
            String key = entry.getKey().toString();
            if (sorted.containsKey(key)) {
                throw new IllegalArgumentException("Duplicate canonical fingerprint map key: " + key);
            }
            sorted.put(key, entry.getValue());
        }
        digest.update((byte) 'M');
        writeInt(digest, sorted.size());
        for (Map.Entry<String, Object> entry : sorted.entrySet()) {
            writeCanonical(digest, entry.getKey());
            writeCanonical(digest, entry.getValue());
        }
        digest.update((byte) ';');
    }

    private static String normalizeDecimal(BigDecimal decimal) {
        if (decimal.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        return decimal.stripTrailingZeros().toPlainString();
    }

    private static void writeInt(MessageDigest digest, int value) {
        digest.update(Integer.toString(value).getBytes(StandardCharsets.UTF_8));
        digest.update((byte) '|');
    }
}
