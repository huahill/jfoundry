package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.domain;

import org.jmolecules.ddd.types.ValueObject;

public record Amount(long cents) implements ValueObject {}
