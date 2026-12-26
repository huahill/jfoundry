package io.huahill.jfoundry.application.idempotency;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandFingerprintTest {

    @Test
    void sha256IsDeterministicAndPreventsDelimiterCollisions() {
        CommandFingerprint first = CommandFingerprint.sha256("a", "bc");
        CommandFingerprint second = CommandFingerprint.sha256("ab", "c");
        CommandFingerprint duplicate = CommandFingerprint.sha256("a", "bc");

        assertThat(first.value()).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(first.matches(duplicate)).isTrue();
        assertThat(first.matches(second)).isFalse();
    }

    @Test
    void sha256DistinguishesNullEmptyAndLiteralNull() {
        CommandFingerprint withNull = CommandFingerprint.sha256("edit", null);
        CommandFingerprint withEmpty = CommandFingerprint.sha256("edit", "");
        CommandFingerprint withLiteral = CommandFingerprint.sha256("edit", "null");

        assertThat(withNull).isNotEqualTo(withEmpty);
        assertThat(withNull).isNotEqualTo(withLiteral);
        assertThat(withEmpty).isNotEqualTo(withLiteral);
    }

    @Test
    void sha256CanonicalizesMapKeyOrderAndBigDecimalScale() {
        Map<String, Object> left = new LinkedHashMap<>();
        left.put("amount", new BigDecimal("10.00"));
        left.put("tags", List.of("ci", "env"));
        left.put("mode", IdempotencyStatus.COMPLETED);

        Map<String, Object> right = new LinkedHashMap<>();
        right.put("mode", IdempotencyStatus.COMPLETED);
        right.put("tags", List.of("ci", "env"));
        right.put("amount", new BigDecimal("10"));

        assertThat(CommandFingerprint.sha256(left)).isEqualTo(CommandFingerprint.sha256(right));
    }

    @Test
    void rejectsBlankOrOversizedValues() {
        assertThatThrownBy(() -> CommandFingerprint.of(" "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CommandFingerprint.of("x".repeat(CommandFingerprint.MAX_LENGTH + 1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IdempotencyScope.of(""))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> IdempotencyKey.of("\t"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
