package io.huahill.jfoundry.domain.specification;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class SpecificationTest {
    @Test
    void lambdaContractIsExplicit() {
        assertTrue(Specification.class.isAnnotationPresent(FunctionalInterface.class));
    }

    @Test
    void composesPredicatesAndShortCircuitsInDeclarationOrder() {
        Specification<String> empty = String::isEmpty;
        Specification<String> unexpected = value -> fail("must not evaluate");
        assertTrue(empty.or(unexpected).isSatisfiedBy(""));
        assertFalse(empty.not().and(unexpected).isSatisfiedBy(""));
        assertTrue(empty.not().and(new AlwaysSpecification<>()).isSatisfiedBy("x"));
        assertFalse(empty.or(new NeverSpecification<>()).isSatisfiedBy("x"));
    }
}
