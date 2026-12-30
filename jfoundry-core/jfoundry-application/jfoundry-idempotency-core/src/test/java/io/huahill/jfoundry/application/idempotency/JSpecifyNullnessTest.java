package io.huahill.jfoundry.application.idempotency;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class JSpecifyNullnessTest {

    @Test
    void idempotencyPackageAndNullableComponentsAreAnnotated() {
        assertThat(IdempotencyRecord.class.getPackage().isAnnotationPresent(NullMarked.class)).isTrue();
        for (String nullableComponent : new String[]{"claimToken", "resultPayload", "resultType",
                "errorCode", "errorMessage", "leaseExpiresAt", "expiresAt"}) {
            boolean present = Arrays.stream(IdempotencyRecord.class.getRecordComponents())
                    .filter(component -> component.getName().equals(nullableComponent))
                    .findFirst()
                    .orElseThrow()
                    .getAnnotatedType()
                    .isAnnotationPresent(Nullable.class);
            assertThat(present).as("IdempotencyRecord.%s should be @Nullable", nullableComponent).isTrue();
        }
    }
}
