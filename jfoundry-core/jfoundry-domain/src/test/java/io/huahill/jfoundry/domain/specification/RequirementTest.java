package io.huahill.jfoundry.domain.specification;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class RequirementTest {

    @Test
    void reportsOnlyTheFirstRejectionAndDoesNotEvaluateLaterRequirements() {
        List<Requirement<String>> rules = List.of(
                Requirement.of("blank", value -> !value.isBlank()),
                Requirement.of("short", value -> value.length() >= 4),
                Requirement.of("unexpected", value -> fail("must not evaluate")));
        assertEquals("blank", Requirement.firstRejection("", rules).orElseThrow());
        assertEquals("short", Requirement.firstRejection("abc", rules).orElseThrow());
    }

    @Test
    void satisfiesEmptyAndPassingListsAndSupportsContravariantSpecifications() {
        Specification<CharSequence> empty = CharSequence::isEmpty;
        Requirement<String> required = Requirement.of("empty", empty.not());
        assertTrue(Requirement.firstRejection("x", List.of(required)).isEmpty());
        assertTrue(Requirement.firstRejection("x", List.of()).isEmpty());
    }

    @Test
    void rejectsInvalidConfigurationAndPropagatesRuleErrors() {
        assertThrows(IllegalArgumentException.class, () -> Requirement.of("  ", value -> true));
        assertThrows(NullPointerException.class, () -> Requirement.of("empty", null));
        var broken = Requirement.<String>of("empty", value -> {
            throw new IllegalStateException("broken");
        });
        assertThrows(IllegalStateException.class, () -> Requirement.firstRejection("x", List.of(broken)));
    }
}
