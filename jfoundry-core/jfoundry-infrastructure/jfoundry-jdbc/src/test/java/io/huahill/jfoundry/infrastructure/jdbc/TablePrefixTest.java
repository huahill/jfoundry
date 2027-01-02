package io.huahill.jfoundry.infrastructure.jdbc;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class TablePrefixTest {

    @Test
    void acceptsDefaultEmptyAndValidCustomPrefixes() {
        assertThat(TablePrefix.validate(TablePrefix.DEFAULT)).isEqualTo("jfoundry_");
        assertThat(TablePrefix.validate("")).isEmpty();
        assertThat(TablePrefix.validate("ci_")).isEqualTo("ci_");
        assertThat(TablePrefix.validate("_tenant1_")).isEqualTo("_tenant1_");
        assertThat(TablePrefix.validate("a".repeat(30))).hasSize(30);
        assertThat(TablePrefix.table("ci_", "outbox_message")).isEqualTo("ci_outbox_message");
        assertThat(TablePrefix.table("", "inbox_message")).isEqualTo("inbox_message");
    }

    @Test
    void rejectsNullMalformedOrOversizedPrefixes() {
        for (String invalid : new String[]{null, "123_", "bad-prefix", "bad prefix", "a;drop", "a".repeat(31)}) {
            assertThat(TablePrefix.isValid(invalid)).isFalse();
            assertThatIllegalArgumentException().isThrownBy(() -> TablePrefix.validate(invalid));
        }
    }
}
