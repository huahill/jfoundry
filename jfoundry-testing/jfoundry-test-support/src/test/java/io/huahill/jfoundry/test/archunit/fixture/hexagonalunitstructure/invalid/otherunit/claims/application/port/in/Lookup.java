package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.otherunit.claims.application.port.in;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.domain.ClaimId;

public interface Lookup {
    boolean exists(ClaimId id);
}
